package dev.btkb

/** The touch buttons that the phone's volume keys press. A null leaves the key to the phone. */
data class VolumeKeys(val up: Int?, val down: Int?) {
    fun format() = "${up ?: ""};${down ?: ""}"

    companion object {
        fun parse(saved: String?): VolumeKeys {
            val parts = saved.orEmpty().split(';')
            fun button(i: Int) = parts.getOrNull(i)?.toIntOrNull()?.takeIf { it in TouchButtons.LABELS.indices }
            return VolumeKeys(button(0), button(1))
        }
    }
}
