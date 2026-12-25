package io.github.janhurn9400.liquidy.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperImportTest {
    private fun ftyp(brand: String) = byteArrayOf(0, 0, 0, 24) + "ftyp$brand".toByteArray() + ByteArray(12)
    private val jpeg = byteArrayOf(-1, -40) + ByteArray(40) { 7 }

    @Test fun findsTheVideoAppendedToAJpeg() =
        assertEquals(jpeg.size, WallpaperImport.embeddedVideoStart(jpeg + ftyp("mp42")))

    @Test fun skipsAHeicsOwnHeader() {
        val heic = ftyp("heic") + ByteArray(30) + byteArrayOf(0, 0, 1, 0) + "mpvd".toByteArray()
        assertEquals(heic.size, WallpaperImport.embeddedVideoStart(heic + ftyp("isom")))
    }

    @Test fun aPlainPhotoHasNone() = assertEquals(-1, WallpaperImport.embeddedVideoStart(jpeg))
}
