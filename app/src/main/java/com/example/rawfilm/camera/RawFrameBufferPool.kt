package com.example.rawfilm.camera

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class RawFrameSlot(
    val slotIndex: Int,
    val buffer: ByteBuffer,
    val byteCount: Int,
    val sequence: Long,
    val metadata: RawFrameMetadata,
)

/**
 * Thread-safe double-buffered direct [ByteBuffer] pool decoupling the Camera2 ImageReader
 * callback thread from the OpenGL ES texture upload thread so camera images can close
 * immediately without stalling the Camera2 buffer queue.
 */
class RawFrameBufferPool {

    private val lock = Any()
    private val buffers = arrayOfNulls<ByteBuffer>(2)
    private val metadataSlots = arrayOfNulls<RawFrameMetadata>(2)
    private val byteCounts = IntArray(2)
    private val sequences = LongArray(2)

    private var activeRenderSlot = -1
    private var latestPublishedSlot = -1
    private var nextSequence = 0L
    private var lastConsumedSequence = 0L

    fun publishFrame(src: ByteBuffer, metadata: RawFrameMetadata) {
        val minRequiredBytes = metadata.rowStrideBytes * metadata.sensorHeight
        val srcDup = src.duplicate().apply { clear() }
        val srcBytes = srcDup.remaining()
        val allocatedBytes = maxOf(srcBytes, minRequiredBytes)

        synchronized(lock) {
            val writeSlot = if (activeRenderSlot == 0) 1 else 0
            var dst = buffers[writeSlot]
            if (dst == null || dst.capacity() < allocatedBytes) {
                dst = ByteBuffer.allocateDirect(allocatedBytes).order(ByteOrder.nativeOrder())
                buffers[writeSlot] = dst
            }

            dst.clear()
            if (srcBytes > allocatedBytes) {
                srcDup.limit(allocatedBytes)
            }
            dst.put(srcDup)
            // Zero-pad tail if the HAL omits padding on the final RAW row.
            while (dst.position() < minRequiredBytes) {
                dst.put(0)
            }
            dst.flip()

            nextSequence += 1L
            metadataSlots[writeSlot] = metadata
            byteCounts[writeSlot] = minRequiredBytes
            sequences[writeSlot] = nextSequence
            latestPublishedSlot = writeSlot
        }
    }

    fun acquireForRender(): RawFrameSlot? {
        synchronized(lock) {
            val slot = latestPublishedSlot
            if (slot < 0) return null
            val seq = sequences[slot]
            if (seq == lastConsumedSequence) return null
            val buf = buffers[slot] ?: return null
            val meta = metadataSlots[slot] ?: return null
            activeRenderSlot = slot
            lastConsumedSequence = seq
            buf.position(0)
            buf.limit(byteCounts[slot])
            return RawFrameSlot(
                slotIndex = slot,
                buffer = buf,
                byteCount = byteCounts[slot],
                sequence = seq,
                metadata = meta,
            )
        }
    }

    fun releaseFromRender(slotIndex: Int) {
        synchronized(lock) {
            if (activeRenderSlot == slotIndex) {
                activeRenderSlot = -1
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            latestPublishedSlot = -1
            lastConsumedSequence = nextSequence
            activeRenderSlot = -1
            metadataSlots[0] = null
            metadataSlots[1] = null
            byteCounts[0] = 0
            byteCounts[1] = 0
        }
    }
}
