package dev.macroid.ui

object ImageCapLimits {
    const val MIN_BYTES = 65_536
    const val MAX_BYTES = 8_388_608
    const val BYTE_STEP = 1_048_576
    const val MIN_DIMENSION = 64
    const val MAX_DIMENSION = 4096
    const val DIMENSION_STEP = 256

    fun canDecreaseBytes(value: Int): Boolean = value > MIN_BYTES

    fun canIncreaseBytes(value: Int): Boolean = value < MAX_BYTES

    fun canDecreaseDimension(value: Int): Boolean = value > MIN_DIMENSION

    fun canIncreaseDimension(value: Int): Boolean = value < MAX_DIMENSION
}
