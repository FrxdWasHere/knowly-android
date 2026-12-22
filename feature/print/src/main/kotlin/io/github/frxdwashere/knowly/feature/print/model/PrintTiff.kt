package io.github.frxdwashere.knowly.feature.print.model

import java.util.zip.Inflater
import kotlin.math.ceil

/**
 * Bounded pure-Kotlin TIFF decoder for print figures.
 *
 * Android has no platform TIFF decoder (`BitmapFactory` returns
 * null for TIFF, and no image library is on the classpath), so a
 * TIFF source used to print as a labelled placeholder. This
 * decoder covers the baseline study/scan subset and rasterizes
 * into the same bounded ARGB raster every other print image
 * becomes, so preview, PDF, DOCX and flattened sheets embed it
 * identically (the loader re-encodes it through the normal
 * PNG/JPEG cap path). Pure JVM: no Android types, so the whole
 * pipeline unit-tests directly, like [PrintSvg].
 *
 * Supported: little- and big-endian classic TIFF (first page
 * only), strips and tiles, chunky and planar sample layout,
 * 1/2/4/8/16 bits per sample (uniform across samples),
 * WhiteIsZero / BlackIsZero gray (with optional alpha), RGB(A),
 * palette colour, CMYK(A), FillOrder 1/2, Orientation 1–8, and
 * compression 1 (none), 5 (LZW, TIFF early-change, MSB-first),
 * 32773 (PackBits) and 8/32946 (zlib/raw Deflate), with
 * horizontal-differencing Predictor 2 for 8/16-bit data.
 *
 * Not supported (degrades to the labelled placeholder, never a
 * crash or a refused export): BigTIFF, JPEG/CCITT/JBIG
 * compression, YCbCr/Lab/CFA photometrics, float or signed
 * samples, 32/64-bit samples, mixed bits-per-sample, more than
 * five samples per pixel, Predictor 3, and pages past the first.
 *
 * Bounds: source at most [MAX_IMAGE_SOURCE_BYTES], each side at
 * most [MAX_TIFF_DIMENSION_PX], at most [MAX_TIFF_PIXELS] pixels
 * and [MAX_TIFF_RAW_BYTES] decompressed bytes. Output is
 * box-averaged down so its longest side is at most the caller's
 * cap ([MAX_IMAGE_DIMENSION_PX] in the loader); the full-size
 * raster is never materialised. Every offset, count and
 * decompressed size is checked against the actual byte array
 * before it is trusted, so a hostile header cannot force a
 * large allocation.
 */

/** Longest TIFF side accepted; longer sides are a placeholder. */
const val MAX_TIFF_DIMENSION_PX: Int = 50_000

/** Pixel cap (a 5000×5000 scan); past it, placeholder. */
const val MAX_TIFF_PIXELS: Long = 25_000_000L

/** Decompressed strip/tile byte cap across the whole image. */
const val MAX_TIFF_RAW_BYTES: Long = 64L * 1024 * 1024

private const val MAX_TIFF_IFD_ENTRIES: Int = 1_024
private const val MAX_TIFF_TAG_VALUES: Int = 262_144

/** One decoded TIFF: row-major ARGB pixels, already downscaled. */
data class TiffRaster(
    val widthPx: Int,
    val heightPx: Int,
    val argb: IntArray,
) {
    override fun equals(other: Any?): Boolean =
        other is TiffRaster && widthPx == other.widthPx &&
            heightPx == other.heightPx && argb.contentEquals(other.argb)

    override fun hashCode(): Int =
        31 * (31 * widthPx + heightPx) + argb.contentHashCode()
}

object PrintTiff {

    /** TIFF magic: `II*\0` or `MM\0*` (BigTIFF `+` is refused). */
    fun isTiff(bytes: ByteArray): Boolean = bytes.size >= 8 &&
        ((bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 42.toByte() && bytes[3] == 0.toByte()) ||
            (bytes[0] == 'M'.code.toByte() &&
                bytes[1] == 'M'.code.toByte() &&
                bytes[2] == 0.toByte() && bytes[3] == 42.toByte()))

    /**
     * Decode the first TIFF page in [bytes] to ARGB, box-averaged
     * so the longest side is at most [maxDimension]. Null on any
     * unsupported feature, bound breach or corrupt structure.
     */
    fun decode(
        bytes: ByteArray,
        maxDimension: Int = MAX_IMAGE_DIMENSION_PX,
    ): TiffRaster? {
        if (!isTiff(bytes) || bytes.size > MAX_IMAGE_SOURCE_BYTES ||
            maxDimension <= 0
        ) {
            return null
        }
        return runCatching { TiffDecoder(bytes, maxDimension).decode() }
            .getOrNull()
    }
}

private class TiffDecoder(
    private val bytes: ByteArray,
    private val maxDimension: Int,
) {
    private val littleEndian: Boolean = bytes[0] == 'I'.code.toByte()

    private fun u8(offset: Int): Int = bytes[offset].toInt() and 0xFF

    private fun u16(offset: Int): Int = if (littleEndian) {
        u8(offset) or (u8(offset + 1) shl 8)
    } else {
        (u8(offset) shl 8) or u8(offset + 1)
    }

    private fun u32(offset: Int): Long = if (littleEndian) {
        u8(offset).toLong() or (u8(offset + 1).toLong() shl 8) or
            (u8(offset + 2).toLong() shl 16) or
            (u8(offset + 3).toLong() shl 24)
    } else {
        (u8(offset).toLong() shl 24) or (u8(offset + 1).toLong() shl 16) or
            (u8(offset + 2).toLong() shl 8) or u8(offset + 3).toLong()
    }

    /** One IFD entry's numeric values (BYTE/SHORT/LONG families). */
    private class Tag(val type: Int, val count: Long, val fieldOffset: Int)

    private val tags = mutableMapOf<Int, Tag>()

    private fun typeSize(type: Int): Int = when (type) {
        1, 2, 6, 7 -> 1
        3, 8 -> 2
        4, 9, 11, 13 -> 4
        5, 10, 12 -> 8
        else -> 0
    }

    /**
     * Numeric values of tag [id] as longs, or null when absent /
     * not a numeric type / pointing outside the file. Counts are
     * capped before allocating, and the value bytes must lie
     * inside [bytes] either way.
     */
    private fun values(id: Int): LongArray? {
        val tag = tags[id] ?: return null
        val size = typeSize(tag.type)
        if (size == 0 || tag.count < 0 ||
            tag.count > MAX_TIFF_TAG_VALUES
        ) {
            return null
        }
        val totalBytes = tag.count * size
        val base = if (totalBytes <= 4) {
            tag.fieldOffset
        } else {
            val pointer = u32(tag.fieldOffset)
            if (pointer > bytes.size - totalBytes) return null
            pointer.toInt()
        }
        if (base < 0 || base + totalBytes > bytes.size) return null
        val out = LongArray(tag.count.toInt())
        for (i in out.indices) {
            val at = base + i * size
            out[i] = when (tag.type) {
                1, 2, 7 -> u8(at).toLong()
                6 -> bytes[at].toLong()
                3 -> u16(at).toLong()
                8 -> u16(at).toShort().toLong()
                4, 13 -> u32(at)
                9 -> u32(at).toInt().toLong()
                else -> return null
            }
        }
        return out
    }

    private fun value(id: Int, default: Long): Long =
        values(id)?.firstOrNull() ?: default

    fun decode(): TiffRaster? {
        val ifdOffset = u32(4)
        if (ifdOffset < 8 || ifdOffset + 2 > bytes.size) return null
        val entryCount = u16(ifdOffset.toInt())
        if (entryCount > MAX_TIFF_IFD_ENTRIES) return null
        val entriesStart = ifdOffset.toInt() + 2
        if (entriesStart + entryCount * 12 > bytes.size) return null
        for (i in 0 until entryCount) {
            val at = entriesStart + i * 12
            val id = u16(at)
            // First occurrence wins; duplicate tags are malformed.
            if (id !in tags) {
                tags[id] = Tag(
                    type = u16(at + 2),
                    count = u32(at + 4),
                    fieldOffset = at + 8,
                )
            }
        }

        val width = value(TAG_IMAGE_WIDTH, 0)
        val height = value(TAG_IMAGE_LENGTH, 0)
        if (width <= 0 || height <= 0 ||
            width > MAX_TIFF_DIMENSION_PX ||
            height > MAX_TIFF_DIMENSION_PX ||
            width * height > MAX_TIFF_PIXELS
        ) {
            return null
        }
        val w = width.toInt()
        val h = height.toInt()

        val samplesPerPixel = value(TAG_SAMPLES_PER_PIXEL, 1).toInt()
        if (samplesPerPixel !in 1..5) return null
        val bitsValues = values(TAG_BITS_PER_SAMPLE)
        val bits = (bitsValues?.firstOrNull() ?: 1L).toInt()
        if (bits !in intArrayOf(1, 2, 4, 8, 16)) return null
        // Mixed bits-per-sample (e.g. RGB565) is not decoded.
        if (bitsValues != null &&
            bitsValues.any { it.toInt() != bits }
        ) {
            return null
        }
        val sampleFormats = values(TAG_SAMPLE_FORMAT)
        if (sampleFormats != null &&
            sampleFormats.any { it != 1L }
        ) {
            return null
        }
        val compression = value(TAG_COMPRESSION, 1).toInt()
        if (compression !in intArrayOf(1, 5, 8, 32773, 32946)) {
            return null
        }
        val photometric = value(TAG_PHOTOMETRIC, -1).toInt()
        val hasAlpha = when (photometric) {
            0, 1 -> when (samplesPerPixel) {
                1 -> false
                2 -> true
                else -> return null
            }
            2 -> when (samplesPerPixel) {
                3 -> false
                4 -> true
                else -> return null
            }
            3 -> if (samplesPerPixel == 1) false else return null
            5 -> when (samplesPerPixel) {
                4 -> false
                5 -> true
                else -> return null
            }
            else -> return null
        }
        val planarTag = value(TAG_PLANAR_CONFIGURATION, 1).toInt()
        if (planarTag !in 1..2) return null
        // Planar layout of a single sample is just chunky.
        val planar = if (samplesPerPixel == 1) 1 else planarTag
        val predictor = value(TAG_PREDICTOR, 1).toInt()
        if (predictor !in 1..2) return null
        if (predictor == 2 && bits !in intArrayOf(8, 16)) return null
        val fillOrder = value(TAG_FILL_ORDER, 1).toInt()
        if (fillOrder !in 1..2) return null
        val orientation = value(TAG_ORIENTATION, 1).toInt()
        if (orientation !in 1..8) return null

        val colorMap: LongArray? = if (photometric == 3) {
            val map = values(TAG_COLOR_MAP) ?: return null
            val entries = 1 shl bits
            if (map.size < entries * 3) return null
            map
        } else {
            null
        }

        val segments = segments(
            w, h, samplesPerPixel, planar,
        ) ?: return null

        // Box-average accumulator over the downscaled output.
        val step = maxOf(
            1,
            ceil(maxOf(w, h).toDouble() / maxDimension).toInt(),
        )
        val outW = (w + step - 1) / step
        val outH = (h + step - 1) / step
        // Semantic channel sums: R, G, B, A (CMYK accumulates
        // C, M, Y in R, G, B and K in a fifth plane of sums when
        // planar; chunky CMYK converts per pixel instead).
        val planarCmyk = planar == 2 && photometric == 5
        val sumChannels = if (planarCmyk) 5 else 4
        val sums = IntArray(outW * outH * sumChannels)
        val counts = IntArray(outW * outH)
        var rawTotal = 0L

        for (segment in segments) {
            val samplesInSegment =
                if (planar == 2) 1 else samplesPerPixel
            val rowBytes = ((segment.dataWidth.toLong() *
                samplesInSegment * bits + 7) / 8).toInt()
            val expected = rowBytes.toLong() * segment.dataHeight
            rawTotal += expected
            if (expected <= 0 || rawTotal > MAX_TIFF_RAW_BYTES) {
                return null
            }
            val raw = decompress(
                compression,
                segment.offset,
                segment.byteCount,
                expected.toInt(),
            ) ?: return null
            if (predictor == 2) {
                applyPredictor(raw, rowBytes, segment.dataHeight, bits,
                    samplesInSegment)
            }
            accumulate(
                raw = raw,
                rowBytes = rowBytes,
                segment = segment,
                imageWidth = w,
                imageHeight = h,
                bits = bits,
                fillOrder = fillOrder,
                photometric = photometric,
                colorMap = colorMap,
                samplesPerPixel = samplesPerPixel,
                planar = planar,
                step = step,
                outW = outW,
                sums = sums,
                sumChannels = sumChannels,
                counts = counts,
            ) ?: return null
        }
        if (counts.any { it == 0 }) return null

        val argb = IntArray(outW * outH)
        for (i in argb.indices) {
            val count = counts[i]
            fun avg(channel: Int): Int =
                (sums[i * sumChannels + channel] + count / 2) / count
            val (r, g, b) = if (planarCmyk) {
                cmykToRgb(avg(0), avg(1), avg(2), avg(3))
            } else {
                Triple(avg(0), avg(1), avg(2))
            }
            val a = when {
                planarCmyk && hasAlpha -> avg(4)
                hasAlpha -> avg(3)
                else -> 0xFF
            }
            argb[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return orient(TiffRaster(outW, outH, argb), orientation)
    }

    /** One strip or tile: where its samples land in the image. */
    private class Segment(
        val offset: Long,
        val byteCount: Long,
        val x0: Int,
        val y0: Int,
        /** Stored sample grid (tiles are padded past the edge). */
        val dataWidth: Int,
        val dataHeight: Int,
        /** Plane index for planar layout, -1 for chunky. */
        val plane: Int,
    )

    private fun segments(
        w: Int,
        h: Int,
        samplesPerPixel: Int,
        planar: Int,
    ): List<Segment>? {
        val planes = if (planar == 2) samplesPerPixel else 1
        val tileOffsets = values(TAG_TILE_OFFSETS)
        if (tileOffsets != null) {
            val tileWidth = value(TAG_TILE_WIDTH, 0)
            val tileHeight = value(TAG_TILE_LENGTH, 0)
            if (tileWidth <= 0 || tileHeight <= 0 ||
                tileWidth > MAX_TIFF_DIMENSION_PX ||
                tileHeight > MAX_TIFF_DIMENSION_PX
            ) {
                return null
            }
            val byteCounts = values(TAG_TILE_BYTE_COUNTS)
                ?: return null
            val across = (w + tileWidth.toInt() - 1) / tileWidth.toInt()
            val down = (h + tileHeight.toInt() - 1) / tileHeight.toInt()
            val perPlane = across.toLong() * down
            if (tileOffsets.size < perPlane * planes ||
                byteCounts.size < perPlane * planes
            ) {
                return null
            }
            val out = mutableListOf<Segment>()
            var index = 0
            for (plane in 0 until planes) {
                for (ty in 0 until down) {
                    for (tx in 0 until across) {
                        out += Segment(
                            offset = tileOffsets[index],
                            byteCount = byteCounts[index],
                            x0 = tx * tileWidth.toInt(),
                            y0 = ty * tileHeight.toInt(),
                            dataWidth = tileWidth.toInt(),
                            dataHeight = tileHeight.toInt(),
                            plane = if (planar == 2) plane else -1,
                        )
                        index++
                    }
                }
            }
            return out
        }
        val stripOffsets = values(TAG_STRIP_OFFSETS) ?: return null
        var rowsPerStrip = value(TAG_ROWS_PER_STRIP, h.toLong())
        if (rowsPerStrip <= 0 || rowsPerStrip > h) {
            // 0xFFFFFFFF means "the whole image" in the spec.
            rowsPerStrip = h.toLong()
        }
        val perPlane = (h + rowsPerStrip.toInt() - 1) /
            rowsPerStrip.toInt()
        if (stripOffsets.size < perPlane.toLong() * planes) return null
        var byteCounts = values(TAG_STRIP_BYTE_COUNTS)
        if (byteCounts == null) {
            // Only an uncompressed single strip can be sized
            // without the tag; anything else is unusable.
            if (value(TAG_COMPRESSION, 1) != 1L ||
                perPlane * planes != 1
            ) {
                return null
            }
            byteCounts = longArrayOf(bytes.size - stripOffsets[0])
        }
        if (byteCounts.size < perPlane.toLong() * planes) return null
        val out = mutableListOf<Segment>()
        var index = 0
        for (plane in 0 until planes) {
            for (strip in 0 until perPlane) {
                val y0 = strip * rowsPerStrip.toInt()
                out += Segment(
                    offset = stripOffsets[index],
                    byteCount = byteCounts[index],
                    x0 = 0,
                    y0 = y0,
                    dataWidth = w,
                    dataHeight = minOf(rowsPerStrip.toInt(), h - y0),
                    plane = if (planar == 2) plane else -1,
                )
                index++
            }
        }
        return out
    }

    private fun decompress(
        compression: Int,
        offset: Long,
        byteCount: Long,
        expected: Int,
    ): ByteArray? {
        if (offset < 0 || byteCount < 0 ||
            offset > bytes.size - byteCount
        ) {
            return null
        }
        val start = offset.toInt()
        val length = byteCount.toInt()
        return when (compression) {
            1 -> {
                if (length < expected) {
                    null
                } else {
                    bytes.copyOfRange(start, start + expected)
                }
            }
            5 -> lzwDecode(start, length, expected)
            32773 -> packBitsDecode(start, length, expected)
            8, 32946 -> deflateDecode(start, length, expected)
            else -> null
        }
    }

    /**
     * TIFF LZW: MSB-first codes, Clear 256 / EOI 257, first free
     * code 258, width 9–12 growing one code early (when the next
     * free code reaches 511 / 1023 / 2047). Output is capped at
     * [expected]; a code past the table is corrupt.
     */
    private fun lzwDecode(
        start: Int,
        length: Int,
        expected: Int,
    ): ByteArray? {
        val out = ByteArray(expected)
        var outSize = 0
        val prefix = IntArray(4096) { -1 }
        val suffix = ByteArray(4096)
        for (i in 0..255) suffix[i] = i.toByte()
        val stack = ByteArray(4098)
        var nextFree = 258
        var width = 9
        var prevCode = -1
        var bitPos = 0L
        val totalBits = length.toLong() * 8

        fun readCode(): Int {
            if (bitPos + width > totalBits) return -1
            var code = 0
            for (i in 0 until width) {
                val bit = bitPos + i
                val byte = bytes[start + (bit / 8).toInt()].toInt()
                code = (code shl 1) or
                    ((byte shr (7 - (bit % 8).toInt())) and 1)
            }
            bitPos += width
            return code
        }

        fun firstByte(code: Int): Byte {
            var current = code
            while (prefix[current] >= 0) current = prefix[current]
            return suffix[current]
        }

        // Emit the string for [code] (plus [extra] for the
        // KwKwK case); false when it would pass the cap.
        fun emit(code: Int, extra: Byte?): Boolean {
            var depth = 0
            var current = code
            while (current >= 0) {
                if (depth >= stack.size) return false
                stack[depth++] = suffix[current]
                current = prefix[current]
            }
            val total = depth + if (extra != null) 1 else 0
            if (outSize + total > expected) return false
            for (i in depth - 1 downTo 0) out[outSize++] = stack[i]
            if (extra != null) out[outSize++] = extra
            return true
        }

        while (true) {
            val code = readCode()
            if (code < 0) break
            when {
                code == 256 -> {
                    nextFree = 258
                    width = 9
                    prevCode = -1
                }
                code == 257 -> break
                prevCode < 0 -> {
                    // First code after a clear (or at the start)
                    // must be a literal; it adds no table entry.
                    if (code > 255) return null
                    if (!emit(code, null)) return null
                    prevCode = code
                }
                else -> {
                    val first: Byte
                    when {
                        code < nextFree -> {
                            first = firstByte(code)
                            if (!emit(code, null)) return null
                        }
                        code == nextFree -> {
                            first = firstByte(prevCode)
                            if (!emit(prevCode, first)) return null
                        }
                        else -> return null
                    }
                    if (nextFree < 4096) {
                        prefix[nextFree] = prevCode
                        suffix[nextFree] = first
                        nextFree++
                        if (width < 12 &&
                            nextFree == (1 shl width) - 1
                        ) {
                            width++
                        }
                    }
                    prevCode = code
                }
            }
            if (outSize == expected) break
        }
        return if (outSize == expected) out else null
    }

    /** PackBits: signed header, literal run / repeat / no-op. */
    private fun packBitsDecode(
        start: Int,
        length: Int,
        expected: Int,
    ): ByteArray? {
        val out = ByteArray(expected)
        var outSize = 0
        var pos = start
        val end = start + length
        while (pos < end && outSize < expected) {
            val header = bytes[pos++].toInt()
            when {
                header in 0..127 -> {
                    val count = header + 1
                    if (pos + count > end ||
                        outSize + count > expected
                    ) {
                        return null
                    }
                    bytes.copyInto(out, outSize, pos, pos + count)
                    pos += count
                    outSize += count
                }
                header in -127..-1 -> {
                    if (pos >= end) return null
                    val count = 1 - header
                    if (outSize + count > expected) return null
                    out.fill(bytes[pos++], outSize, outSize + count)
                    outSize += count
                }
                else -> Unit // -128: no-op
            }
        }
        return if (outSize == expected) out else null
    }

    /** Zlib (32946 / Adobe 8), with a raw-Deflate fallback. */
    private fun deflateDecode(
        start: Int,
        length: Int,
        expected: Int,
    ): ByteArray? {
        for (nowrap in booleanArrayOf(false, true)) {
            val inflater = Inflater(nowrap)
            try {
                inflater.setInput(bytes, start, length)
                val out = ByteArray(expected)
                var outSize = 0
                while (outSize < expected) {
                    val count = inflater.inflate(
                        out, outSize, expected - outSize,
                    )
                    if (count <= 0) break
                    outSize += count
                }
                if (outSize == expected) return out
            } catch (e: Exception) {
                // Try the other framing, then give up.
            } finally {
                inflater.end()
            }
        }
        return null
    }

    /** Predictor 2: each sample gains its left neighbour. */
    private fun applyPredictor(
        raw: ByteArray,
        rowBytes: Int,
        rows: Int,
        bits: Int,
        samplesInSegment: Int,
    ) {
        if (bits == 8) {
            for (row in 0 until rows) {
                val base = row * rowBytes
                for (i in samplesInSegment until rowBytes) {
                    raw[base + i] = (raw[base + i] +
                        raw[base + i - samplesInSegment]).toByte()
                }
            }
        } else { // 16-bit, file byte order
            val stride = samplesInSegment * 2
            for (row in 0 until rows) {
                val base = row * rowBytes
                var i = stride
                while (i + 1 < rowBytes) {
                    val prev = read16(raw, base + i - stride)
                    val value = (read16(raw, base + i) + prev) and 0xFFFF
                    write16(raw, base + i, value)
                    i += 2
                }
            }
        }
    }

    private fun read16(raw: ByteArray, offset: Int): Int =
        if (littleEndian) {
            (raw[offset].toInt() and 0xFF) or
                ((raw[offset + 1].toInt() and 0xFF) shl 8)
        } else {
            ((raw[offset].toInt() and 0xFF) shl 8) or
                (raw[offset + 1].toInt() and 0xFF)
        }

    private fun write16(raw: ByteArray, offset: Int, value: Int) {
        if (littleEndian) {
            raw[offset] = value.toByte()
            raw[offset + 1] = (value shr 8).toByte()
        } else {
            raw[offset] = (value shr 8).toByte()
            raw[offset + 1] = value.toByte()
        }
    }

    /**
     * Convert one segment's samples into the box-average sums.
     * Returns null only for a palette index outside the colour
     * map. Tile padding past the image edge is skipped.
     */
    private fun accumulate(
        raw: ByteArray,
        rowBytes: Int,
        segment: Segment,
        imageWidth: Int,
        imageHeight: Int,
        bits: Int,
        fillOrder: Int,
        photometric: Int,
        colorMap: LongArray?,
        samplesPerPixel: Int,
        planar: Int,
        step: Int,
        outW: Int,
        sums: IntArray,
        sumChannels: Int,
        counts: IntArray,
    ): Unit? {
        val samplesInSegment = if (planar == 2) 1 else samplesPerPixel
        val maxSample = (1 shl bits) - 1
        fun scale(sample: Int): Int =
            if (bits == 8) sample else (sample * 255 + maxSample / 2) / maxSample

        // Sample reader over one row: rows are byte-aligned,
        // samples pack MSB-first (FillOrder 2 flips each byte).
        fun sampleAt(row: Int, index: Int): Int {
            val bitIndex = index * bits
            val byteIndex = row * rowBytes + bitIndex / 8
            return when (bits) {
                8 -> raw[byteIndex].toInt() and 0xFF
                16 -> read16(raw, byteIndex)
                else -> {
                    var byte = raw[byteIndex].toInt() and 0xFF
                    if (fillOrder == 2) {
                        byte = Integer.reverse(byte) ushr 24
                    }
                    val shift = 8 - bits - (bitIndex % 8)
                    (byte shr shift) and maxSample
                }
            }
        }

        val visibleWidth = minOf(
            segment.dataWidth, imageWidth - segment.x0,
        )
        val visibleHeight = minOf(
            segment.dataHeight, imageHeight - segment.y0,
        )
        if (visibleWidth <= 0 || visibleHeight <= 0) return Unit
        for (row in 0 until visibleHeight) {
            val y = segment.y0 + row
            val outRow = (y / step) * outW
            for (col in 0 until visibleWidth) {
                val x = segment.x0 + col
                val outIndex = outRow + x / step
                val base = outIndex * sumChannels
                if (planar == 2) {
                    val value = scale(sampleAt(row, col))
                    when (photometric) {
                        0, 1 -> {
                            val gray = if (photometric == 0) {
                                255 - value
                            } else {
                                value
                            }
                            if (segment.plane == 0) {
                                sums[base] += gray
                                sums[base + 1] += gray
                                sums[base + 2] += gray
                                counts[outIndex]++
                            } else {
                                sums[base + 3] += value
                            }
                        }
                        2 -> {
                            sums[base + segment.plane] += value
                            if (segment.plane == 0) counts[outIndex]++
                        }
                        5 -> {
                            // C, M, Y, K, A accumulate raw and
                            // convert at the end (see decode()).
                            sums[base + segment.plane] += value
                            if (segment.plane == 0) counts[outIndex]++
                        }
                        else -> return null
                    }
                    continue
                }
                val first = col * samplesInSegment
                val (r, g, b, a) = when (photometric) {
                    0, 1 -> {
                        val value = scale(sampleAt(row, first))
                        val gray = if (photometric == 0) {
                            255 - value
                        } else {
                            value
                        }
                        val alpha = if (samplesPerPixel == 2) {
                            scale(sampleAt(row, first + 1))
                        } else {
                            255
                        }
                        intArrayOf(gray, gray, gray, alpha)
                    }
                    2 -> intArrayOf(
                        scale(sampleAt(row, first)),
                        scale(sampleAt(row, first + 1)),
                        scale(sampleAt(row, first + 2)),
                        if (samplesPerPixel == 4) {
                            scale(sampleAt(row, first + 3))
                        } else {
                            255
                        },
                    )
                    3 -> {
                        val index = sampleAt(row, first)
                        val map = colorMap ?: return null
                        val entries = 1 shl bits
                        if (index >= entries) return null
                        intArrayOf(
                            (map[index] shr 8).toInt() and 0xFF,
                            (map[entries + index] shr 8).toInt() and 0xFF,
                            (map[entries * 2 + index] shr 8).toInt() and 0xFF,
                            255,
                        )
                    }
                    5 -> {
                        val (cr, cg, cb) = cmykToRgb(
                            scale(sampleAt(row, first)),
                            scale(sampleAt(row, first + 1)),
                            scale(sampleAt(row, first + 2)),
                            scale(sampleAt(row, first + 3)),
                        )
                        intArrayOf(
                            cr, cg, cb,
                            if (samplesPerPixel == 5) {
                                scale(sampleAt(row, first + 4))
                            } else {
                                255
                            },
                        )
                    }
                    else -> return null
                }
                sums[base] += r
                sums[base + 1] += g
                sums[base + 2] += b
                sums[base + 3] += a
                counts[outIndex]++
            }
        }
        return Unit
    }

    private fun cmykToRgb(c: Int, m: Int, y: Int, k: Int): Triple<Int, Int, Int> =
        Triple(
            (255 - c) * (255 - k) / 255,
            (255 - m) * (255 - k) / 255,
            (255 - y) * (255 - k) / 255,
        )

    /** Orientation 1–8 applied to the downscaled raster. */
    private fun orient(raster: TiffRaster, orientation: Int): TiffRaster {
        if (orientation == 1) return raster
        val w = raster.widthPx
        val h = raster.heightPx
        val swap = orientation >= 5
        val outW = if (swap) h else w
        val outH = if (swap) w else h
        val out = IntArray(outW * outH)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val (ox, oy) = when (orientation) {
                    2 -> (w - 1 - x) to y
                    3 -> (w - 1 - x) to (h - 1 - y)
                    4 -> x to (h - 1 - y)
                    5 -> y to x
                    6 -> (h - 1 - y) to x
                    7 -> (h - 1 - y) to (w - 1 - x)
                    else -> y to (w - 1 - x) // 8
                }
                out[oy * outW + ox] = raster.argb[y * w + x]
            }
        }
        return TiffRaster(outW, outH, out)
    }

    private companion object {
        const val TAG_IMAGE_WIDTH: Int = 256
        const val TAG_IMAGE_LENGTH: Int = 257
        const val TAG_BITS_PER_SAMPLE: Int = 258
        const val TAG_COMPRESSION: Int = 259
        const val TAG_PHOTOMETRIC: Int = 262
        const val TAG_FILL_ORDER: Int = 266
        const val TAG_STRIP_OFFSETS: Int = 273
        const val TAG_ORIENTATION: Int = 274
        const val TAG_SAMPLES_PER_PIXEL: Int = 277
        const val TAG_ROWS_PER_STRIP: Int = 278
        const val TAG_STRIP_BYTE_COUNTS: Int = 279
        const val TAG_PLANAR_CONFIGURATION: Int = 284
        const val TAG_PREDICTOR: Int = 317
        const val TAG_COLOR_MAP: Int = 320
        const val TAG_TILE_WIDTH: Int = 322
        const val TAG_TILE_LENGTH: Int = 323
        const val TAG_TILE_OFFSETS: Int = 324
        const val TAG_TILE_BYTE_COUNTS: Int = 325
        const val TAG_SAMPLE_FORMAT: Int = 339
    }
}
