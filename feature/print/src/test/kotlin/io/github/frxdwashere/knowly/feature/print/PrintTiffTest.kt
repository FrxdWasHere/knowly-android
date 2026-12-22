package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.model.PrintTiff
import io.github.frxdwashere.knowly.feature.print.model.deflatePrintBytes
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bounded pure-Kotlin TIFF decoding for print figures:
 * uncompressed / LZW / PackBits / Deflate strips and tiles,
 * gray/RGB(A)/palette/CMYK, 1–16 bits, planar layout,
 * predictor, orientation and box-average downscale — and
 * labelled-placeholder rejection (null) for everything outside
 * the subset or past the bounds.
 */
class PrintTiffTest {

    // ------------------------------------------------------------ builder

    private companion object {
        const val SHORT: Int = 3
        const val LONG: Int = 4
    }

    /**
     * Minimal classic-TIFF writer for tests. [tags] maps tag id
     * to (type, values); [offsetTags] maps a tag id to indexes
     * into [blobs], whose file offsets become the tag values.
     */
    private fun tiff(
        littleEndian: Boolean = true,
        tags: Map<Int, Pair<Int, List<Long>>>,
        blobs: List<ByteArray> = emptyList(),
        offsetTags: Map<Int, List<Int>> = emptyMap(),
    ): ByteArray {
        val allTags = sortedMapOf<Int, Pair<Int, List<Long>>>()
        allTags.putAll(tags)
        for ((id, indexes) in offsetTags) {
            allTags[id] = LONG to indexes.map { -1L - it }
        }
        fun typeSize(type: Int): Int = if (type == SHORT) 2 else 4
        var externalBytes = 0
        for ((_, typeAndValues) in allTags) {
            val total = typeSize(typeAndValues.first) *
                typeAndValues.second.size
            if (total > 4) externalBytes += total
        }
        val ifdBytes = 2 + allTags.size * 12 + 4
        val blobBase = 8 + ifdBytes + externalBytes
        val blobOffsets = mutableListOf<Int>()
        var cursor = blobBase
        for (blob in blobs) {
            blobOffsets += cursor
            cursor += blob.size
        }
        fun resolved(values: List<Long>): List<Long> = values.map {
            if (it < 0) blobOffsets[(-1 - it).toInt()].toLong() else it
        }

        val out = ByteArrayOutputStream()
        fun write16(value: Int) {
            if (littleEndian) {
                out.write(value and 0xFF); out.write((value shr 8) and 0xFF)
            } else {
                out.write((value shr 8) and 0xFF); out.write(value and 0xFF)
            }
        }
        fun write32(value: Long) {
            val shifts = if (littleEndian) {
                intArrayOf(0, 8, 16, 24)
            } else {
                intArrayOf(24, 16, 8, 0)
            }
            for (shift in shifts) {
                out.write(((value shr shift) and 0xFF).toInt())
            }
        }
        fun writeValues(type: Int, values: List<Long>) {
            for (value in values) {
                if (type == SHORT) write16(value.toInt()) else write32(value)
            }
        }

        out.write(if (littleEndian) 'I'.code else 'M'.code)
        out.write(if (littleEndian) 'I'.code else 'M'.code)
        write16(42)
        write32(8)
        write16(allTags.size)
        var externalCursor = 8 + ifdBytes
        val external = ByteArrayOutputStream()
        for ((id, typeAndValues) in allTags) {
            val (type, rawValues) = typeAndValues
            val values = resolved(rawValues)
            write16(id)
            write16(type)
            write32(values.size.toLong())
            val total = typeSize(type) * values.size
            if (total <= 4) {
                val before = out.size()
                writeValues(type, values)
                repeat(4 - (out.size() - before)) { out.write(0) }
            } else {
                write32(externalCursor.toLong())
                externalCursor += total
                // Buffer the external values in entry order.
                val saved = ByteArrayOutputStream()
                for (value in values) {
                    if (type == SHORT) {
                        if (littleEndian) {
                            saved.write(value.toInt() and 0xFF)
                            saved.write((value.toInt() shr 8) and 0xFF)
                        } else {
                            saved.write((value.toInt() shr 8) and 0xFF)
                            saved.write(value.toInt() and 0xFF)
                        }
                    } else {
                        val shifts = if (littleEndian) {
                            intArrayOf(0, 8, 16, 24)
                        } else {
                            intArrayOf(24, 16, 8, 0)
                        }
                        for (shift in shifts) {
                            saved.write(
                                ((value shr shift) and 0xFF).toInt(),
                            )
                        }
                    }
                }
                external.write(saved.toByteArray())
            }
        }
        write32(0)
        out.write(external.toByteArray())
        for (blob in blobs) out.write(blob)
        return out.toByteArray()
    }

    /** One-strip image with the usual baseline tags. */
    private fun stripTiff(
        width: Int,
        height: Int,
        strip: ByteArray,
        littleEndian: Boolean = true,
        bits: Int = 8,
        compression: Int = 1,
        photometric: Int = 1,
        samplesPerPixel: Int = 1,
        extraTags: Map<Int, Pair<Int, List<Long>>> = emptyMap(),
    ): ByteArray {
        val tags = mutableMapOf(
            256 to (LONG to listOf(width.toLong())),
            257 to (LONG to listOf(height.toLong())),
            258 to (SHORT to List(samplesPerPixel) { bits.toLong() }),
            259 to (SHORT to listOf(compression.toLong())),
            262 to (SHORT to listOf(photometric.toLong())),
            277 to (SHORT to listOf(samplesPerPixel.toLong())),
            278 to (LONG to listOf(height.toLong())),
            279 to (LONG to listOf(strip.size.toLong())),
            284 to (SHORT to listOf(1L)),
        )
        tags.putAll(extraTags)
        return tiff(
            littleEndian = littleEndian,
            tags = tags,
            blobs = listOf(strip),
            offsetTags = mapOf(273 to listOf(0)),
        )
    }

    private fun argb(r: Int, g: Int, b: Int, a: Int = 0xFF): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun gray(value: Int, a: Int = 0xFF): Int =
        argb(value, value, value, a)

    // ------------------------------------------------------------ basics

    @Test
    fun uncompressedRgbLittleEndian() {
        val raster = PrintTiff.decode(
            stripTiff(
                2, 2,
                byteArrayOf(
                    255.toByte(), 0, 0, 0, 255.toByte(), 0,
                    0, 0, 255.toByte(), 10, 20, 30,
                ),
                photometric = 2, samplesPerPixel = 3,
            ),
        )!!
        assertEquals(2, raster.widthPx)
        assertEquals(2, raster.heightPx)
        assertArrayEquals(
            intArrayOf(
                argb(255, 0, 0), argb(0, 255, 0),
                argb(0, 0, 255), argb(10, 20, 30),
            ),
            raster.argb,
        )
    }

    @Test
    fun bigEndianWhiteIsZeroGrayAndAlpha() {
        val raster = PrintTiff.decode(
            stripTiff(
                2, 1,
                byteArrayOf(0, 0x80.toByte(), 255.toByte(), 0x40),
                littleEndian = false,
                photometric = 0, samplesPerPixel = 2,
            ),
        )!!
        // WhiteIsZero inverts gray; alpha passes through.
        assertArrayEquals(
            intArrayOf(gray(255, 0x80), gray(0, 0x40)),
            raster.argb,
        )
    }

    @Test
    fun bilevelAndLowBitGray() {
        // 1-bit BlackIsZero, 10 px: 10110010 11......
        val bilevel = PrintTiff.decode(
            stripTiff(
                10, 1,
                byteArrayOf(0xB2.toByte(), 0xC0.toByte()),
                bits = 1,
            ),
        )!!
        assertArrayEquals(
            intArrayOf(
                gray(255), gray(0), gray(255), gray(255), gray(0),
                gray(0), gray(255), gray(0), gray(255), gray(255),
            ),
            bilevel.argb,
        )
        // 4-bit gray scales 0..15 onto 0..255.
        val fourBit = PrintTiff.decode(
            stripTiff(4, 1, byteArrayOf(0x0F, 0x78), bits = 4),
        )!!
        assertArrayEquals(
            intArrayOf(gray(0), gray(255), gray(119), gray(136)),
            fourBit.argb,
        )
        // FillOrder 2 reads each byte LSB-first.
        val fillOrder = PrintTiff.decode(
            stripTiff(
                8, 1, byteArrayOf(0x01), bits = 1,
                extraTags = mapOf(266 to (SHORT to listOf(2L))),
            ),
        )!!
        assertEquals(gray(255), fillOrder.argb[0])
        assertEquals(gray(0), fillOrder.argb[1])
    }

    @Test
    fun sixteenBitGrayAndRgb() {
        val gray16 = PrintTiff.decode(
            stripTiff(
                3, 1,
                byteArrayOf(
                    0, 0, 0, 0x80.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                ),
                bits = 16,
            ),
        )!!
        assertArrayEquals(
            intArrayOf(gray(0), gray(128), gray(255)), gray16.argb,
        )
    }

    @Test
    fun paletteAndCmyk() {
        // 2-bit palette: red, green, blue, yellow.
        val colorMap = listOf(
            65535L, 0L, 0L, 65535L, // reds
            0L, 65535L, 0L, 65535L, // greens
            0L, 0L, 65535L, 0L, // blues
        )
        val palette = PrintTiff.decode(
            stripTiff(
                4, 1, byteArrayOf(0x1B), bits = 2, photometric = 3,
                extraTags = mapOf(320 to (SHORT to colorMap)),
            ),
        )!!
        assertArrayEquals(
            intArrayOf(
                argb(255, 0, 0), argb(0, 255, 0),
                argb(0, 0, 255), argb(255, 255, 0),
            ),
            palette.argb,
        )
        val cmyk = PrintTiff.decode(
            stripTiff(
                2, 1,
                byteArrayOf(
                    0, 255.toByte(), 255.toByte(), 0,
                    255.toByte(), 0, 0, 128.toByte(),
                ),
                photometric = 5, samplesPerPixel = 4,
            ),
        )!!
        assertEquals(argb(255, 0, 0), cmyk.argb[0])
        assertEquals(argb(0, 127, 127), cmyk.argb[1])
    }

    @Test
    fun multipleStripsPlanarAndTiles() {
        // Two strips, one row each.
        val strips = tiff(
            tags = mapOf(
                256 to (LONG to listOf(2L)),
                257 to (LONG to listOf(2L)),
                258 to (SHORT to listOf(8L)),
                259 to (SHORT to listOf(1L)),
                262 to (SHORT to listOf(1L)),
                277 to (SHORT to listOf(1L)),
                278 to (LONG to listOf(1L)),
                279 to (LONG to listOf(2L, 2L)),
            ),
            blobs = listOf(
                byteArrayOf(10, 20), byteArrayOf(30, 40),
            ),
            offsetTags = mapOf(273 to listOf(0, 1)),
        )
        assertArrayEquals(
            intArrayOf(gray(10), gray(20), gray(30), gray(40)),
            PrintTiff.decode(strips)!!.argb,
        )
        // Planar RGB: one strip per plane.
        val planar = tiff(
            tags = mapOf(
                256 to (LONG to listOf(2L)),
                257 to (LONG to listOf(1L)),
                258 to (SHORT to listOf(8L, 8L, 8L)),
                259 to (SHORT to listOf(1L)),
                262 to (SHORT to listOf(2L)),
                277 to (SHORT to listOf(3L)),
                278 to (LONG to listOf(1L)),
                279 to (LONG to listOf(2L, 2L, 2L)),
                284 to (SHORT to listOf(2L)),
            ),
            blobs = listOf(
                byteArrayOf(255.toByte(), 0),
                byteArrayOf(0, 255.toByte()),
                byteArrayOf(0, 0),
            ),
            offsetTags = mapOf(273 to listOf(0, 1, 2)),
        )
        assertArrayEquals(
            intArrayOf(argb(255, 0, 0), argb(0, 255, 0)),
            PrintTiff.decode(planar)!!.argb,
        )
        // Tiles 2x2 over a 3x3 image: edge tiles are padded.
        fun tile(vararg values: Int): ByteArray =
            ByteArray(values.size) { values[it].toByte() }
        val tiled = tiff(
            tags = mapOf(
                256 to (LONG to listOf(3L)),
                257 to (LONG to listOf(3L)),
                258 to (SHORT to listOf(8L)),
                259 to (SHORT to listOf(1L)),
                262 to (SHORT to listOf(1L)),
                277 to (SHORT to listOf(1L)),
                322 to (LONG to listOf(2L)),
                323 to (LONG to listOf(2L)),
                325 to (LONG to listOf(4L, 4L, 4L, 4L)),
            ),
            blobs = listOf(
                tile(1, 2, 4, 5), tile(3, 99, 6, 99),
                tile(7, 8, 99, 99), tile(9, 99, 99, 99),
            ),
            offsetTags = mapOf(324 to listOf(0, 1, 2, 3)),
        )
        assertArrayEquals(
            intArrayOf(
                gray(1), gray(2), gray(3),
                gray(4), gray(5), gray(6),
                gray(7), gray(8), gray(9),
            ),
            PrintTiff.decode(tiled)!!.argb,
        )
    }

    @Test
    fun orientationRotatesOutput() {
        val raster = PrintTiff.decode(
            stripTiff(
                2, 1, byteArrayOf(10, 200.toByte()),
                extraTags = mapOf(274 to (SHORT to listOf(6L))),
            ),
        )!!
        // Orientation 6: rotate 90° clockwise to display.
        assertEquals(1, raster.widthPx)
        assertEquals(2, raster.heightPx)
        assertArrayEquals(
            intArrayOf(gray(10), gray(200)), raster.argb,
        )
    }

    @Test
    fun downscaleBoxAverages() {
        val raster = PrintTiff.decode(
            stripTiff(
                4, 1,
                byteArrayOf(0, 100, 200.toByte(), 255.toByte()),
            ),
            maxDimension = 2,
        )!!
        assertEquals(2, raster.widthPx)
        assertArrayEquals(
            intArrayOf(gray(50), gray(228)), raster.argb,
        )
    }

    // ------------------------------------------------------------ compression

    @Test
    fun packBitsStrip() {
        // Repeat 0x2A five times, copy 1,2,3, no-op, repeat 9 twice.
        val strip = byteArrayOf(
            -4, 0x2A, 2, 1, 2, 3, -128, -1, 9,
        )
        val raster = PrintTiff.decode(
            stripTiff(10, 1, strip, compression = 32773),
        )!!
        assertArrayEquals(
            intArrayOf(
                gray(42), gray(42), gray(42), gray(42), gray(42),
                gray(1), gray(2), gray(3), gray(9), gray(9),
            ),
            raster.argb,
        )
    }

    @Test
    fun lzwKnownVector() {
        // TIFF-style LZW of 07 07 07 08 08 07 07 06 06:
        // codes 256,7,258,8,8,258,6,6,257 at 9 bits MSB-first.
        val strip = byteArrayOf(
            0x80.toByte(), 0x01, 0xE0.toByte(), 0x40, 0x80.toByte(),
            0x44, 0x08, 0x0C, 0x06, 0x80.toByte(), 0x80.toByte(),
        )
        val raster = PrintTiff.decode(
            stripTiff(9, 1, strip, compression = 5),
        )!!
        assertArrayEquals(
            intArrayOf(7, 7, 7, 8, 8, 7, 7, 6, 6)
                .map { gray(it) }.toIntArray(),
            raster.argb,
        )
    }

    /**
     * Reference TIFF LZW encoder (early-change widths) so the
     * decoder is exercised across the 511/1023/2047 width
     * boundaries, not just on a nine-code strip.
     */
    private fun lzwEncode(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var bitBuffer = 0
        var bitCount = 0
        var width = 9
        fun emit(code: Int) {
            bitBuffer = (bitBuffer shl width) or code
            bitCount += width
            while (bitCount >= 8) {
                bitCount -= 8
                out.write((bitBuffer shr bitCount) and 0xFF)
            }
            bitBuffer = bitBuffer and ((1 shl bitCount) - 1)
        }
        val table = mutableMapOf<List<Byte>, Int>()
        var nextFree = 258
        emit(256)
        var prefix = listOf(data[0])
        for (i in 1 until data.size) {
            val extended = prefix + data[i]
            if (extended in table) {
                prefix = extended
            } else {
                emit(
                    if (prefix.size == 1) {
                        prefix[0].toInt() and 0xFF
                    } else {
                        table.getValue(prefix)
                    },
                )
                if (nextFree < 4096) {
                    table[extended] = nextFree++
                    // Encoder is one entry ahead of the decoder:
                    // widen when its next free code fills the
                    // width, matching the decoder's early change.
                    if (width < 12 && nextFree == (1 shl width)) {
                        width++
                    }
                }
                prefix = listOf(data[i])
            }
        }
        emit(
            if (prefix.size == 1) {
                prefix[0].toInt() and 0xFF
            } else {
                table.getValue(prefix)
            },
        )
        // The decoder adds one more entry for that final code
        // and may widen before the EOI.
        if (width < 12 && nextFree == (1 shl width) - 1) width++
        emit(257)
        if (bitCount > 0) {
            out.write((bitBuffer shl (8 - bitCount)) and 0xFF)
        }
        return out.toByteArray()
    }

    @Test
    fun lzwCrossesWidthBoundaries() {
        // Deterministic pseudo-random gray data: the dictionary
        // grows past the 511, 1023 and 2047 early-change points.
        var state = 0x12345678
        val data = ByteArray(48 * 48) {
            state = state * 1103515245 + 12345
            (state ushr 16).toByte()
        }
        val raster = PrintTiff.decode(
            stripTiff(48, 48, lzwEncode(data), compression = 5),
        )!!
        assertArrayEquals(
            data.map { gray(it.toInt() and 0xFF) }.toIntArray(),
            raster.argb,
        )
    }

    @Test
    fun libtiffLzwFixture() {
        // 40x30 gray, random pixels (seed 42), written by
        // Pillow/libtiff with compression=tiff_lzw: a real
        // encoder's stream, not this file's own.
        val hex = "49492a00f0050000800e4188c3e9c88e3416360200f179bcee0d32b58e0e54700ca2d8572389e6e560d05ec218add60870b3ac7ec11425972621185ce894141dc66c2473a174535ead4d6881215cfa5376309147053070ea1050b35122136284d8ff653a89287239f90cdb662e4e0467e0b830382745c40c561bbd00051d2215c394b378a0e800a18b6364c1949cbf290014afa048e5729d3d074f62815be0464020bcca8876c1b0cc9f662fdc0e71e9f8e62056828ea70018903c751104152243ca39f06d21bc8f8f26818460316e2d5b0d27786c641f672b46e7f31185ca476c1751cec3f899c4320c81c5e792ab41f0f636b343c54610058e8774249b0f9279852e6f0e87d401d0cbd0a01d1497c46223c33b2a1414b59428534280f4876510d32ea508940875066128da43886590463e97a488a070134021321a888438761b09e459203595e3410e7d1000d05e6c11a0b00255084430a4711b402072130980917a259b82082a4e9740a16e358fe1a16a6809e3c8a62d1a6060b6551a43f9102886e61826780e2331d6599383a0e4060c46615047046471666615207076428b6438261b9bc581406f876628c24102c6f800321746e046549401f9324f1a25399c4b882311ae610b24d19e00136490d66e148771c4710da790ac159225585e3c13c398ca258180b8fa7984a749a8319887e9983e0960106c6c8e02d1da0c8fe1f1d2221da51450720a2799cc420fc469f03d1187084e490f045956518522309a3b188270da101a868152771a80f8d26b98e051847a0065a13063a247c8e0459be7c01c63958678a87788206992068546d88a760ba0c90a6114e361d0539589a1ae40852780120d166390460a01e3f0cc0509c3d08079074379dc419782a8742993e1b81a4f980658ca130f81a1341e82a589b65e8465700c6b9f41b1ba5c9d6271bc2d1147b9dc6f912528fa1611c730f8769845601c7e94c2e9f23616a4215c4791a028c2158f6681f43d9e67d9ca0405e4b0e2678f84e178791606c9525a1d045138400ec1e8c45087a2f0c4371ee46920198c64b8e85c0b64d00e201180b8364a8807d86803122781ea7095c2f034409e81d042669f612836268984d8563f8786a8e6611cc711306d9380f064350d843852280f42c04c28002689cc7812a080ec49920740483b90e329b21d0e6261102433c2a13a499c01f9de4d99c459f8700520a1ba529000685c3a814448282c9e07111c2e1be7d85c78164689545206a29150691fa4999a091d0169424094a1d99c001d869836301727f9c40d0d044087e01f01f01c1e82889f00e340178730743b01e04e1fe254458d41ee3c43e0e9094310308450462346a0ae110004480981f4130720f71602a8608e91481803d0c40ee3480b0a21e430c6284d1fa048200a9066384198e900e1246884f04c3c0438ad1960a4540c21443e4090230f024c3a02e1bc0c8198e30aa2640701728a2585b8bf1b81283e8d20b815c2c8281861ec7f0490ec3b0410eb104010770930a0094710b0132364400e9134194620f706c1e4618b712e25c058ca1180100c8fe1241d45a0700c2200230310282787081117410c1709714e3502c8660862ec458541063d84b8ad0743bc130480e632c5d82e19401c4383f1d02f0430c317c0dc3b8f101829c388201da2686883b08e05c0989b1f80ec1887808a318740bd1ac13c6a0321f43404781017a1bc718e30f02e4190bc16e07c6588d0c20f87402e0d80280c8aa0f8100348230d41b83b8a80960044684a0842002c83801a10c038b70f22940405910e068200d7074080798e51720dc7387102c2687500f03e3d4668da06e3ec71825052290258216f0298618961d03701903a0dc370738741a62b4740cc1a80c0500da1402085f84e1e40881702b05e374188be0840785403e1a46c80d09313e2d01a86c09e3d8390371662f01d08e0e636c0688801c1704589e15a2cc0185c0923341184801e0b8370c01ac3a05705017a27c5302b03413c2801905222c710d91f03886a08b0dc0e8580dc0702447c89d02e1c06501c0061a04d06c08c2084a0a707a00c7f0dc0b21086107516a090658151be0247582714036c678d51280e86780a14c15c758b905a4040090000010300010000002800000001010300010000001e00000002010300010000000800000003010300010000000500000006010300010000000100000011010400010000000800000016010300010000001e0000001701040001000000e80500001c010300010000000100000000000000"
        val bytes = ByteArray(hex.length / 2) {
            hex.substring(it * 2, it * 2 + 2).toInt(16).toByte()
        }
        val raster = PrintTiff.decode(bytes)!!
        assertEquals(40, raster.widthPx)
        assertEquals(30, raster.heightPx)
        assertEquals(
            listOf(57, 12, 140, 125, 114, 71, 52, 44),
            raster.argb.take(8).map { it and 0xFF },
        )
        assertEquals(
            listOf(58, 207, 10, 166, 87, 235, 185, 45),
            raster.argb.takeLast(8).map { it and 0xFF },
        )
        assertEquals(155093, raster.argb.sumOf { it and 0xFF })
    }

    @Test
    fun deflateWithPredictor() {
        // RGB row 10,20,30 15,25,35 stored differenced:
        // 10,20,30, 5,5,5 with Predictor 2.
        val strip = deflatePrintBytes(
            byteArrayOf(10, 20, 30, 5, 5, 5),
        )
        val raster = PrintTiff.decode(
            stripTiff(
                2, 1, strip, compression = 32946,
                photometric = 2, samplesPerPixel = 3,
                extraTags = mapOf(317 to (SHORT to listOf(2L))),
            ),
        )!!
        assertArrayEquals(
            intArrayOf(argb(10, 20, 30), argb(15, 25, 35)),
            raster.argb,
        )
    }

    // ------------------------------------------------------------ rejection

    @Test
    fun unsupportedAndCorruptReturnNull() {
        assertFalse(PrintTiff.isTiff(byteArrayOf(1, 2, 3)))
        assertNull(PrintTiff.decode(byteArrayOf(1, 2, 3)))
        // BigTIFF magic 43.
        val bigTiff = stripTiff(1, 1, byteArrayOf(7))
        bigTiff[2] = 43
        assertFalse(PrintTiff.isTiff(bigTiff))
        assertNull(PrintTiff.decode(bigTiff))
        // JPEG compression and YCbCr photometric: placeholder.
        assertNull(
            PrintTiff.decode(
                stripTiff(1, 1, byteArrayOf(7), compression = 7),
            ),
        )
        assertNull(
            PrintTiff.decode(
                stripTiff(
                    1, 1, byteArrayOf(7, 8, 9),
                    photometric = 6, samplesPerPixel = 3,
                ),
            ),
        )
        // Float samples.
        assertNull(
            PrintTiff.decode(
                stripTiff(
                    1, 1, byteArrayOf(7),
                    extraTags = mapOf(339 to (SHORT to listOf(3L))),
                ),
            ),
        )
        // Truncated strip data.
        assertNull(
            PrintTiff.decode(stripTiff(4, 4, byteArrayOf(1, 2, 3))),
        )
        // Dimensions past the bound.
        assertNull(
            PrintTiff.decode(
                stripTiff(50_001, 1, byteArrayOf(1)),
            ),
        )
        // PackBits run past the expected size.
        assertNull(
            PrintTiff.decode(
                stripTiff(
                    2, 1, byteArrayOf(-10, 5), compression = 32773,
                ),
            ),
        )
        // LZW code past the table.
        assertNull(
            PrintTiff.decode(
                stripTiff(
                    4, 1,
                    byteArrayOf(
                        0x80.toByte(), 0x40, 0x7F, 0xC0.toByte(),
                    ),
                    compression = 5,
                ),
            ),
        )
        assertTrue(
            PrintTiff.isTiff(stripTiff(1, 1, byteArrayOf(7))),
        )
    }
}
