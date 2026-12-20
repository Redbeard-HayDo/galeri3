package com.example.fotografduzenleyici.scan

/** Galeride oluşturulacak klasör adları. Tüm klasörler [ROOT] altındadır. */
object FolderNames {
    const val ROOT = "Pictures/Galeri Düzenleyici/"
    const val SCREENSHOT = "Ekran görüntüleri"
    const val DOCUMENT = "Belgeler ve kağıtlar"
    const val MEME = "Mimler"
    const val RECEIVED = "Gelenler"
    const val COUNTRIES = "Ülkeler"
    const val LANDMARK = "Tarihi yapılar ve simge yerler"
    const val LANDSCAPE = "Manzaralar"
    const val TRASH = "Silinecekler"

    /** Önizlemede gösterim sırası: normal klasörler önce, "Silinecekler" en sonda. */
    fun sortIndex(name: String): Int = when {
        name == SCREENSHOT -> 0
        name == DOCUMENT -> 1
        name == MEME -> 2
        name == RECEIVED -> 3
        name.startsWith("$COUNTRIES/") -> 4
        name == LANDMARK -> 5
        name == LANDSCAPE -> 6
        name == TRASH -> 9
        else -> 8
    }
}

class PlanPhoto(val id: Long, val relativePath: String, val tags: Set<String>)

/** [folder]: ROOT'a göre klasör, [destPath]: MediaStore RELATIVE_PATH değeri (sonda "/"). */
data class PlannedMove(val photoId: Long, val folder: String, val destPath: String)

/**
 * Etiketlerden "hangi fotoğraf hangi klasöre taşınsın" planını çıkarır. Yalnızca PLAN üretir;
 * dosyalara dokunmaz. Bir dosya tek klasörde durabildiği için öncelik sırası vardır.
 */
object OrganizePlanner {

    fun folderFor(tags: Set<String>): String? {
        val country = tags.firstOrNull { it.startsWith(PhotoTags.COUNTRY_PREFIX) }
            ?.removePrefix(PhotoTags.COUNTRY_PREFIX)
        return when {
            PhotoTags.TRASH in tags -> FolderNames.TRASH
            PhotoTags.SCREENSHOT in tags -> FolderNames.SCREENSHOT
            PhotoTags.DOCUMENT in tags -> FolderNames.DOCUMENT
            PhotoTags.MEME in tags -> FolderNames.MEME
            PhotoTags.RECEIVED in tags -> FolderNames.RECEIVED
            country != null -> FolderNames.COUNTRIES + "/" + sanitize(country)
            PhotoTags.LANDMARK in tags -> FolderNames.LANDMARK
            PhotoTags.LANDSCAPE in tags -> FolderNames.LANDSCAPE
            else -> null
        }
    }

    /**
     * [includeReceived] false ise WhatsApp/Telegram gibi uygulamalardan gelen fotoğraflara hiç dokunulmaz:
     * o uygulamalar dosyayı eski yerinde arar, taşınırsa sohbetlerde görünmeyebilir.
     */
    fun plan(photos: List<PlanPhoto>, includeReceived: Boolean): List<PlannedMove> {
        val moves = ArrayList<PlannedMove>()
        for (p in photos) {
            if (!includeReceived && PhotoTags.RECEIVED in p.tags) continue
            val folder = folderFor(p.tags) ?: continue
            val dest = FolderNames.ROOT + folder + "/"
            val current = p.relativePath.trim()
            if (current.startsWith(dest, ignoreCase = true)) continue
            // Ekran görüntüsü zaten kendi klasöründeyse yerinde kalsın
            if (folder == FolderNames.SCREENSHOT && "screenshot" in current.lowercase()) continue
            moves += PlannedMove(p.id, folder, dest)
        }
        return moves
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "-").trim().ifEmpty { "Diğer" }
}
