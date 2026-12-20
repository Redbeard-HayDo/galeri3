package com.example.fotografduzenleyici.scan

/** Veritabanında saklanan etiket adları. Albümler bu etiketlerden oluşur. */
object PhotoTags {
    const val SCREENSHOT = "screenshot"
    const val DOCUMENT = "document"
    const val MEME = "meme"
    const val RECEIVED = "received"
    const val LANDSCAPE = "landscape"
    const val LANDMARK = "landmark"
    const val COUNTRY_PREFIX = "country:"

    /** Silinmesi önerilen fotoğraf. Hiçbir şey otomatik silinmez; yalnızca ayrı klasörde toplanır. */
    const val TRASH = "trash"
    const val REASON_PREFIX = "reason:"
    const val REASON_BLURRY = "reason:blurry"
    const val REASON_DARK = "reason:dark"
    const val REASON_DUPLICATE = "reason:duplicate"

    /** Albüm listesinde bu sırayla gösterilir; ülkeler bunların ardından gelir. */
    val ORDER = listOf(SCREENSHOT, DOCUMENT, MEME, RECEIVED, LANDSCAPE, LANDMARK)
}

/** Bir fotoğraf hakkında toplanan ipuçları. */
data class PhotoSignals(
    /** Klasör/dosya adı ekran görüntüsünü gösteriyor mu? */
    val screenshotPath: Boolean,
    /** Mesajlaşma/sosyal uygulama klasöründen mi geldi? */
    val received: Boolean,
    /** EXIF'te kamera marka/modeli var mı? (Gerçek kamera fotoğrafı göstergesi) */
    val hasCameraExif: Boolean,
    /** ML Kit etiketleri: etiket -> güven (0..1) */
    val labels: Map<String, Float>,
    /** OCR ile bulunan boşluksuz karakter sayısı (OCR çalışmadıysa 0). */
    val textChars: Int,
    val faceCount: Int,
    /** GPS'ten bulunan ülke adı (Türkçe) veya null. */
    val country: String?,
    /** Keskinlik (Laplace varyansı), ortalama parlaklık ve parlaklık sapması; ölçülemediyse null. */
    val sharpness: Float? = null,
    val lumaMean: Float? = null,
    val lumaStd: Float? = null,
)

/**
 * Kurallara dayalı tür tespiti. Yapay zekâ modeli yalnızca etiket ve yazı miktarını verir;
 * kararı burada, eşikleriyle birlikte okunabilir şekilde veriyoruz ki ayarlanabilsin.
 */
object PhotoClassifier {

    private val NATURE = setOf(
        "Mountain", "Lake", "Beach", "Forest", "Field", "Desert", "Dune", "Glacier", "Iceberg",
        "Canyon", "Cliff", "Sunset", "Himalayan", "Volcano", "Prairie", "Aurora", "Rainbow",
        "Jungle", "Cave", "Swamp", "Waterfall", "River", "Reef", "Sand", "Fog", "Storm",
    )
    private val LANDMARKS = setOf(
        "Monument", "Castle", "Palace", "Temple", "Mosque", "Church", "Cathedral", "Tower",
        "Skyline", "Skyscraper", "Ruins", "Museum", "Lighthouse", "Bridge", "Statue",
    )
    private val DOCUMENT_LABELS = setOf(
        "Paper", "Receipt", "Passport", "Newspaper", "News", "Menu",
        "Whiteboard", "Blackboard", "Presentation",
    )
    private val SCREEN_LABELS = setOf("Screenshot", "Web page")

    // Eşikler
    private const val SCREENSHOT_LABEL_MIN = 0.7f
    private const val DOCUMENT_LABEL_MIN = 0.5f
    private const val OCR_HINT_MIN = 0.4f
    private const val NATURE_MIN = 0.6f
    private const val LANDMARK_MIN = 0.6f
    private const val DOCUMENT_TEXT_WITH_LABEL = 40
    private const val DOCUMENT_TEXT_ALONE = 300
    private const val MEME_TEXT_MIN = 8
    private const val DARK_MEAN_MAX = 12f    // neredeyse simsiyah (cep/obje kapağı çekimi)
    private const val BLANK_STD_MAX = 6f     // neredeyse tek renk (boş kare)
    private const val BLUR_MAX = 20f         // Laplace varyansı bunun altı = bulanık

    private fun score(labels: Map<String, Float>, names: Set<String>): Float =
        names.maxOfOrNull { labels[it] ?: 0f } ?: 0f

    fun isScreenshot(s: PhotoSignals): Boolean =
        s.screenshotPath || (!s.hasCameraExif && score(s.labels, SCREEN_LABELS) >= SCREENSHOT_LABEL_MIN)

    /** OCR pahalıdır; yalnızca sonucu karara etki edecekse çalıştırılır. */
    fun needsOcr(s: PhotoSignals): Boolean =
        !isScreenshot(s) &&
            (s.received || !s.hasCameraExif || score(s.labels, DOCUMENT_LABELS) >= OCR_HINT_MIN)

    fun classify(s: PhotoSignals): Set<String> {
        val tags = linkedSetOf<String>()
        if (s.received) tags += PhotoTags.RECEIVED

        val screenshot = isScreenshot(s)
        var document = false
        var meme = false
        if (screenshot) {
            tags += PhotoTags.SCREENSHOT
        } else {
            document = (score(s.labels, DOCUMENT_LABELS) >= DOCUMENT_LABEL_MIN && s.textChars >= DOCUMENT_TEXT_WITH_LABEL) ||
                (s.textChars >= DOCUMENT_TEXT_ALONE && s.faceCount == 0)
            if (document) {
                tags += PhotoTags.DOCUMENT
            } else {
                val notFromCamera = s.received || !s.hasCameraExif
                meme = notFromCamera &&
                    (s.textChars in MEME_TEXT_MIN until DOCUMENT_TEXT_ALONE || (s.labels["Comics"] ?: 0f) >= 0.5f)
                if (meme) tags += PhotoTags.MEME
            }
        }

        if (!screenshot && !document && !meme) {
            if (s.faceCount == 0 && score(s.labels, NATURE) >= NATURE_MIN) tags += PhotoTags.LANDSCAPE
            if (score(s.labels, LANDMARKS) >= LANDMARK_MIN) tags += PhotoTags.LANDMARK
            // Ülke albümü yalnızca "gezi/çekim" fotoğrafları için
            if (!s.received && s.country != null) tags += PhotoTags.COUNTRY_PREFIX + s.country
        }

        // Silinmesi önerilenler (yalnızca öneri; dosya silinmez)
        if (!screenshot) {
            val mean = s.lumaMean
            val std = s.lumaStd
            val sharp = s.sharpness
            if (mean != null && std != null && (mean < DARK_MEAN_MAX || std < BLANK_STD_MAX)) {
                tags += PhotoTags.REASON_DARK
            } else if (
                sharp != null && sharp < BLUR_MAX && s.hasCameraExif && !s.received && !document &&
                score(s.labels, NATURE) < NATURE_MIN && (s.labels["Sky"] ?: 0f) < 0.8f
            ) {
                // Gökyüzü/deniz gibi düz sahneler doğal olarak düşük keskinlik verir; onlar hariç tutulur.
                tags += PhotoTags.REASON_BLURRY
            }
        }
        if (PhotoTags.REASON_DARK in tags || PhotoTags.REASON_BLURRY in tags) tags += PhotoTags.TRASH
        return tags
    }
}
