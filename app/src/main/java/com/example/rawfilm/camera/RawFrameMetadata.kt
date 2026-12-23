package com.example.rawfilm.camera

data class RawFrameMetadata(
    val sensorWidth: Int,
    val sensorHeight: Int,
    val rowStrideBytes: Int,
    val bayerPattern: Int,
    val blackLevel: FloatArray,
    val whiteLevel: Float,
    val wbGains: FloatArray,
    val camToLinearSrgbColMajor: FloatArray,
    val sensorOrientation: Int,
    val isFrontCamera: Boolean,
    val exposureTimeNs: Long,
    val iso: Int,
    val focalLengthMm: Float,
    val aperture: Float,
    val estimatedCctKelvin: Float,
    val timestampNs: Long,
    val lensId: String,
    val lensLabel: String,
    val noiseProfileS: Float = 0f,
    val noiseProfileO: Float = 0f,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawFrameMetadata) return false
        return sensorWidth == other.sensorWidth &&
            sensorHeight == other.sensorHeight &&
            rowStrideBytes == other.rowStrideBytes &&
            bayerPattern == other.bayerPattern &&
            blackLevel.contentEquals(other.blackLevel) &&
            whiteLevel == other.whiteLevel &&
            wbGains.contentEquals(other.wbGains) &&
            camToLinearSrgbColMajor.contentEquals(other.camToLinearSrgbColMajor) &&
            sensorOrientation == other.sensorOrientation &&
            isFrontCamera == other.isFrontCamera &&
            exposureTimeNs == other.exposureTimeNs &&
            iso == other.iso &&
            focalLengthMm == other.focalLengthMm &&
            aperture == other.aperture &&
            estimatedCctKelvin == other.estimatedCctKelvin &&
            timestampNs == other.timestampNs &&
            lensId == other.lensId &&
            lensLabel == other.lensLabel &&
            noiseProfileS == other.noiseProfileS &&
            noiseProfileO == other.noiseProfileO
    }

    override fun hashCode(): Int {
        var result = sensorWidth
        result = 31 * result + sensorHeight
        result = 31 * result + rowStrideBytes
        result = 31 * result + bayerPattern
        result = 31 * result + blackLevel.contentHashCode()
        result = 31 * result + whiteLevel.hashCode()
        result = 31 * result + wbGains.contentHashCode()
        result = 31 * result + camToLinearSrgbColMajor.contentHashCode()
        result = 31 * result + sensorOrientation
        result = 31 * result + isFrontCamera.hashCode()
        result = 31 * result + exposureTimeNs.hashCode()
        result = 31 * result + iso
        result = 31 * result + focalLengthMm.hashCode()
        result = 31 * result + aperture.hashCode()
        result = 31 * result + estimatedCctKelvin.hashCode()
        result = 31 * result + timestampNs.hashCode()
        result = 31 * result + lensId.hashCode()
        result = 31 * result + lensLabel.hashCode()
        result = 31 * result + noiseProfileS.hashCode()
        result = 31 * result + noiseProfileO.hashCode()
        return result
    }

    companion object {
        fun estimateNoiseProfileFromIso(iso: Int): Pair<Float, Float> {
            val isoScale = iso.coerceAtLeast(50) / 100f
            val s = isoScale * 3.5e-4f
            val o = isoScale * isoScale * 1.2e-6f
            return Pair(s, o)
        }
    }
}
