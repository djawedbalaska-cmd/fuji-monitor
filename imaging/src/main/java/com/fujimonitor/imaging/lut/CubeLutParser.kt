package com.fujimonitor.imaging.lut

/** Parses standard 3D `.cube` LUT text into a [CubeLut]. */
object CubeLutParser {
    private val WHITESPACE = Regex("\\s+")

    /**
     * Reads `LUT_3D_SIZE` and any `DOMAIN_MIN`/`DOMAIN_MAX` declarations, then exactly
     * `size³` RGB triplets. Blank lines, `#` comments and `TITLE` lines are ignored.
     * 1D tables and malformed input return [Result.failure].
     */
    fun parse(text: String): Result<CubeLut> = runCatching {
        var size: Int? = null
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        var sawDomainMin = false
        var sawDomainMax = false
        val triplets = ArrayList<FloatArray>()

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach

            val parts = line.split(WHITESPACE)
            when (parts[0].uppercase()) {
                "TITLE" -> Unit
                "LUT_3D_SIZE" -> {
                    require(size == null) { "duplicate LUT_3D_SIZE" }
                    val parsed = parts.getOrNull(1)?.toIntOrNull()
                    require(parts.size == 2 && parsed != null && parsed in 1..MAX_SIZE) {
                        "invalid LUT_3D_SIZE"
                    }
                    size = parsed
                }
                "DOMAIN_MIN" -> {
                    require(!sawDomainMin) { "duplicate DOMAIN_MIN" }
                    domainMin = parseDomain(parts)
                    sawDomainMin = true
                }
                "DOMAIN_MAX" -> {
                    require(!sawDomainMax) { "duplicate DOMAIN_MAX" }
                    domainMax = parseDomain(parts)
                    sawDomainMax = true
                }
                "LUT_1D_SIZE", "LUT_1D_INPUT_RANGE" ->
                    throw IllegalArgumentException("1D LUTs are not supported")
                else -> {
                    require(size != null) { "LUT_3D_SIZE must precede LUT values" }
                    require(parts.size == 3) { "expected an RGB triplet, got: $line" }
                    triplets.add(
                        floatArrayOf(parts[0].toFiniteFloat(), parts[1].toFiniteFloat(), parts[2].toFiniteFloat()),
                    )
                }
            }
        }

        val tableSize = requireNotNull(size) { "missing LUT_3D_SIZE" }
        val expected = tableSize * tableSize * tableSize
        require(triplets.size == expected) { "expected $expected RGB triplets, got ${triplets.size}" }
        for (channel in 0 until 3) {
            require(domainMin[channel] < domainMax[channel]) { "DOMAIN_MAX must exceed DOMAIN_MIN" }
        }

        val data = FloatArray(expected * 3)
        for (index in 0 until expected) {
            val triplet = triplets[index]
            val offset = index * 3
            data[offset] = triplet[0]
            data[offset + 1] = triplet[1]
            data[offset + 2] = triplet[2]
        }
        CubeLut(tableSize, data, domainMin, domainMax)
    }

    private fun parseDomain(parts: List<String>): FloatArray {
        require(parts.size == 2 || parts.size == 4) { "domain must have one or three values" }
        val first = parts[1].toFiniteFloat()
        val values = if (parts.size == 2) floatArrayOf(first, first, first) else
            floatArrayOf(first, parts[2].toFiniteFloat(), parts[3].toFiniteFloat())
        return values
    }

    private fun String.toFiniteFloat(): Float {
        val value = toFloatOrNull() ?: throw IllegalArgumentException("invalid float: $this")
        require(value.isFinite()) { "non-finite float: $this" }
        return value
    }

    private const val MAX_SIZE = 256
}
