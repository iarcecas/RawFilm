package com.example.rawfilm.storage

import androidx.exifinterface.media.ExifInterface
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.pipeline.ViewfinderGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CaptureMetadataTest {

    @Test
    fun computeExportDimensions_handlesAllAspectRatiosAndOrientations() {
        val p43 = ViewfinderGeometry.computeExportDimensions(4080, 3060, 90, 0, false, AspectRatioMode.RATIO_4_3)
        assertEquals(Pair(3060, 4080), p43)

        val l43 = ViewfinderGeometry.computeExportDimensions(4080, 3060, 90, 90, false, AspectRatioMode.RATIO_4_3)
        assertEquals(Pair(4080, 3060), l43)

        val p32 = ViewfinderGeometry.computeExportDimensions(4080, 3060, 90, 0, false, AspectRatioMode.RATIO_3_2)
        assertEquals(Pair(2720, 4080), p32)

        val p169 = ViewfinderGeometry.computeExportDimensions(4080, 3060, 90, 0, false, AspectRatioMode.RATIO_16_9)
        assertEquals(0, p169.first % 2)
        assertEquals(0, p169.second % 2)
        assertEquals(16f / 9f, p169.second.toFloat() / p169.first.toFloat(), 0.005f)
    }

    @Test
    fun repackRawBufferIfNeeded_zeroCopiesPackedAndStripsPadding() {
        // Packed 4x2 (rowStride = 8 bytes)
        val packed = ByteBuffer.allocateDirect(16).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 8) packed.putShort((100 + i).toShort())
        packed.flip()
        val same = MediaStoreSaver.repackRawBufferIfNeeded(packed, 4, 2, 8)
        assertEquals(16, same.remaining())
        assertEquals(100, same.getShort(0).toInt() and 0xFFFF)
        assertEquals(107, same.getShort(14).toInt() and 0xFFFF)

        // Padded 4x2 (rowStride = 12 bytes, 4 bytes padding per row)
        val padded = ByteBuffer.allocateDirect(24).order(ByteOrder.LITTLE_ENDIAN)
        for (row in 0..1) {
            for (col in 0..3) padded.putShort((200 + row * 10 + col).toShort())
            padded.putInt(0xDEAD) // padding bytes
        }
        padded.flip()
        val stripped = MediaStoreSaver.repackRawBufferIfNeeded(padded, 4, 2, 12)
        assertEquals(16, stripped.remaining())
        assertTrue(stripped.getShort(0).toInt() == 200)
        assertTrue(stripped.getShort(6).toInt() == 203)
        assertTrue(stripped.getShort(8).toInt() == 210)
        assertTrue(stripped.getShort(14).toInt() == 213)
    }

    @Test
    fun exifOrientationForCapture_mapsBackAndFrontRotations() {
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, MediaStoreSaver.exifOrientationForCapture(90, 0, false))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, MediaStoreSaver.exifOrientationForCapture(90, 90, false))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_180, MediaStoreSaver.exifOrientationForCapture(90, 270, false))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_270, MediaStoreSaver.exifOrientationForCapture(90, 180, false))
        assertEquals(ExifInterface.ORIENTATION_TRANSVERSE, MediaStoreSaver.exifOrientationForCapture(270, 0, true))
    }

    @Test
    fun albumRelativePath_splitsDngAndJpegFolders() {
        assertEquals("Pictures/RawFilm", MediaStoreSaver.DNG_RELATIVE_PATH)
        assertEquals("DCIM/Camera", MediaStoreSaver.JPEG_RELATIVE_PATH)
        assertEquals("Pictures/RawFilm", MediaStoreSaver.ALBUM_RELATIVE_PATH)
    }
}
