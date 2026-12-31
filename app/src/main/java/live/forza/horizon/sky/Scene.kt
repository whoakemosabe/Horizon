package live.forza.horizon.sky

import live.forza.horizon.R
import live.forza.horizon.data.Spot
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The land under the sky. The ones in Iceland are real views, made from the height map and the colors
 * that satellites measured. [peak] is how high the land goes, in pixels above the shoreline. [near] holds
 * the places that a view is for.
 */
enum class Scene(val label: String, val peak: Int, val land: Int, val info: Int, val left: Int, val right: Int, val lamp: Int?, val small: Int, vararg val near: Pair<Double, Double>) {
    Reykjanes("Reykjanes", 235, R.drawable.scene_reykjanes_land, R.drawable.scene_reykjanes_info, R.drawable.scene_reykjanes_left, R.drawable.scene_reykjanes_right, R.drawable.scene_reykjanes_lamp, R.drawable.scene_reykjanes_small,
        63.98 to -22.55, 63.84 to -22.43, 63.85 to -22.2),
    Reykjavik("Reykjavík, Esja", 285, R.drawable.scene_reykjavik_land, R.drawable.scene_reykjavik_info, R.drawable.scene_reykjavik_left, R.drawable.scene_reykjavik_right, R.drawable.scene_reykjavik_lamp, R.drawable.scene_reykjavik_small,
        64.14 to -21.92, 64.04 to -21.98, 64.32 to -22.07),
    Borgarnes("Borgarfjörður", 350, R.drawable.scene_borgarnes_land, R.drawable.scene_borgarnes_info, R.drawable.scene_borgarnes_left, R.drawable.scene_borgarnes_right, R.drawable.scene_borgarnes_lamp, R.drawable.scene_borgarnes_small,
        64.54 to -21.92, 64.7 to -21.3),
    Snaefellsnes("Snæfellsjökull", 331, R.drawable.scene_snaefellsnes_land, R.drawable.scene_snaefellsnes_info, R.drawable.scene_snaefellsnes_left, R.drawable.scene_snaefellsnes_right, R.drawable.scene_snaefellsnes_lamp, R.drawable.scene_snaefellsnes_small,
        64.89 to -23.71, 64.78 to -23.6),
    Grundarfjordur("Kirkjufell", 440, R.drawable.scene_grundarfjordur_land, R.drawable.scene_grundarfjordur_info, R.drawable.scene_grundarfjordur_left, R.drawable.scene_grundarfjordur_right, null, R.drawable.scene_grundarfjordur_small,
        64.92 to -23.26, 65.07 to -22.73),
    Isafjordur("Westfjords", 384, R.drawable.scene_isafjordur_land, R.drawable.scene_isafjordur_info, R.drawable.scene_isafjordur_left, R.drawable.scene_isafjordur_right, R.drawable.scene_isafjordur_lamp, R.drawable.scene_isafjordur_small,
        66.07 to -23.12, 65.6 to -24.0, 65.7 to -21.68, 65.87 to -23.49),
    Blonduos("Húnaflói", 298, R.drawable.scene_blonduos_land, R.drawable.scene_blonduos_info, R.drawable.scene_blonduos_left, R.drawable.scene_blonduos_right, R.drawable.scene_blonduos_lamp, R.drawable.scene_blonduos_small,
        65.66 to -20.28, 65.4 to -20.94),
    Saudarkrokur("Skagafjörður", 257, R.drawable.scene_saudarkrokur_land, R.drawable.scene_saudarkrokur_info, R.drawable.scene_saudarkrokur_left, R.drawable.scene_saudarkrokur_right, R.drawable.scene_saudarkrokur_lamp, R.drawable.scene_saudarkrokur_small,
        65.75 to -19.65, 65.55 to -19.45),
    Siglufjordur("Siglufjörður", 276, R.drawable.scene_siglufjordur_land, R.drawable.scene_siglufjordur_info, R.drawable.scene_siglufjordur_left, R.drawable.scene_siglufjordur_right, R.drawable.scene_siglufjordur_lamp, R.drawable.scene_siglufjordur_small,
        66.15 to -18.91, 66.07 to -18.65),
    Akureyri("Eyjafjörður", 348, R.drawable.scene_akureyri_land, R.drawable.scene_akureyri_info, R.drawable.scene_akureyri_left, R.drawable.scene_akureyri_right, R.drawable.scene_akureyri_lamp, R.drawable.scene_akureyri_small,
        65.68 to -18.09, 65.97 to -18.53),
    Husavik("Skjálfandi Bay", 291, R.drawable.scene_husavik_land, R.drawable.scene_husavik_info, R.drawable.scene_husavik_left, R.drawable.scene_husavik_right, null, R.drawable.scene_husavik_small,
        66.04 to -17.34, 66.3 to -16.45),
    Myvatn("Mývatn", 231, R.drawable.scene_myvatn_land, R.drawable.scene_myvatn_info, R.drawable.scene_myvatn_left, R.drawable.scene_myvatn_right, null, R.drawable.scene_myvatn_small,
        65.6 to -17.0, 65.64 to -16.8),
    Vopnafjordur("Vopnafjörður", 307, R.drawable.scene_vopnafjordur_land, R.drawable.scene_vopnafjordur_info, R.drawable.scene_vopnafjordur_left, R.drawable.scene_vopnafjordur_right, R.drawable.scene_vopnafjordur_lamp, R.drawable.scene_vopnafjordur_small,
        65.75 to -14.83, 66.2 to -15.33),
    Egilsstadir("Lagarfljót", 184, R.drawable.scene_egilsstadir_land, R.drawable.scene_egilsstadir_info, R.drawable.scene_egilsstadir_left, R.drawable.scene_egilsstadir_right, R.drawable.scene_egilsstadir_lamp, R.drawable.scene_egilsstadir_small,
        65.26 to -14.4),
    Seydisfjordur("East fjords", 357, R.drawable.scene_seydisfjordur_land, R.drawable.scene_seydisfjordur_info, R.drawable.scene_seydisfjordur_left, R.drawable.scene_seydisfjordur_right, R.drawable.scene_seydisfjordur_lamp, R.drawable.scene_seydisfjordur_small,
        65.26 to -14.0, 65.15 to -13.69, 65.03 to -14.22, 64.93 to -14.01),
    Djupivogur("Búlandstindur", 367, R.drawable.scene_djupivogur_land, R.drawable.scene_djupivogur_info, R.drawable.scene_djupivogur_left, R.drawable.scene_djupivogur_right, R.drawable.scene_djupivogur_lamp, R.drawable.scene_djupivogur_small,
        64.66 to -14.28, 64.79 to -14.01),
    Hofn("Vestrahorn", 399, R.drawable.scene_hofn_land, R.drawable.scene_hofn_info, R.drawable.scene_hofn_left, R.drawable.scene_hofn_right, null, R.drawable.scene_hofn_small,
        64.25 to -15.21),
    Oraefi("Öræfajökull", 352, R.drawable.scene_oraefi_land, R.drawable.scene_oraefi_info, R.drawable.scene_oraefi_left, R.drawable.scene_oraefi_right, R.drawable.scene_oraefi_lamp, R.drawable.scene_oraefi_small,
        63.98 to -16.6, 64.05 to -16.2, 63.79 to -18.05),
    Vik("Vík, Reynisdrangar", 251, R.drawable.scene_vik_land, R.drawable.scene_vik_info, R.drawable.scene_vik_left, R.drawable.scene_vik_right, null, R.drawable.scene_vik_small,
        63.42 to -19.0),
    Vestmannaeyjar("Westman Islands", 325, R.drawable.scene_vestmannaeyjar_land, R.drawable.scene_vestmannaeyjar_info, R.drawable.scene_vestmannaeyjar_left, R.drawable.scene_vestmannaeyjar_right, R.drawable.scene_vestmannaeyjar_lamp, R.drawable.scene_vestmannaeyjar_small,
        63.44 to -20.27),
    Selfoss("Ingólfsfjall", 259, R.drawable.scene_selfoss_land, R.drawable.scene_selfoss_info, R.drawable.scene_selfoss_left, R.drawable.scene_selfoss_right, R.drawable.scene_selfoss_lamp, R.drawable.scene_selfoss_small,
        63.93 to -21.0, 64.0 to -21.19, 63.86 to -21.15),
    Hella("Hekla", 200, R.drawable.scene_hella_land, R.drawable.scene_hella_info, R.drawable.scene_hella_left, R.drawable.scene_hella_right, R.drawable.scene_hella_lamp, R.drawable.scene_hella_small,
        63.835 to -20.4, 64.1 to -20.3),
    Hvolsvollur("Eyjafjallajökull", 290, R.drawable.scene_hvolsvollur_land, R.drawable.scene_hvolsvollur_info, R.drawable.scene_hvolsvollur_left, R.drawable.scene_hvolsvollur_right, R.drawable.scene_hvolsvollur_lamp, R.drawable.scene_hvolsvollur_small,
        63.75 to -20.22, 63.53 to -19.5),
    Thingvellir("Þingvellir", 254, R.drawable.scene_thingvellir_land, R.drawable.scene_thingvellir_info, R.drawable.scene_thingvellir_left, R.drawable.scene_thingvellir_right, R.drawable.scene_thingvellir_lamp, R.drawable.scene_thingvellir_small,
        64.255 to -21.13, 64.21 to -20.73),
    Herdubreid("Herðubreið", 250, R.drawable.scene_herdubreid_land, R.drawable.scene_herdubreid_info, R.drawable.scene_herdubreid_left, R.drawable.scene_herdubreid_right, null, R.drawable.scene_herdubreid_small,
        65.0 to -16.5, 64.8 to -18.5, 64.4 to -18.9),
    Mountain("Mountain", 560, R.drawable.art_land, R.drawable.art_info, R.drawable.art_left, R.drawable.art_right, null, R.drawable.scene_mountain_small),
    Coast("Coast", 341, R.drawable.scene_coast_land, R.drawable.scene_coast_info, R.drawable.scene_coast_left, R.drawable.scene_coast_right, R.drawable.scene_coast_lamp, R.drawable.scene_coast_small),
    Hills("Hills", 295, R.drawable.scene_hills_land, R.drawable.scene_hills_info, R.drawable.scene_hills_left, R.drawable.scene_hills_right, null, R.drawable.scene_hills_small),
    City("City", 504, R.drawable.scene_city_land, R.drawable.scene_city_info, R.drawable.scene_city_left, R.drawable.scene_city_right, R.drawable.scene_city_lamp, R.drawable.scene_city_small),
    Desert("Desert", 392, R.drawable.scene_desert_land, R.drawable.scene_desert_info, R.drawable.scene_desert_left, R.drawable.scene_desert_right, null, R.drawable.scene_desert_small);

    companion object {
        /** The one that the user chose, or else the one that fits. */
        fun of(s: Spot): Scene = entries.firstOrNull { it.name == s.scene } ?: at(s)

        /** The nearest view in Iceland. Anywhere else a scene that suits the place. */
        fun at(s: Spot): Scene {
            if (s.lat in 63.1..66.7 && s.lon in -24.8..-13.2) return entries.filter { it.near.isNotEmpty() }.minBy { v ->
                v.near.minOf { (lat, lon) -> hypot(lat - s.lat, (lon - s.lon) * cos(s.lat * PI / 180)) }
            }
            return when {
                s.people > 400_000 -> City
                dry.any { (lat, lon) -> s.lat in lat && s.lon in lon } -> Desert
                s.high > 600 -> Mountain
                s.high < 40 -> Coast
                else -> Hills
            }
        }

        /** The hot deserts, roughly. */
        private val dry = listOf(
            17.0..30.5 to -16.0..34.0, 13.0..32.5 to 34.0..60.0, 26.0..34.0 to 52.0..62.0, 24.0..29.0 to 68.0..73.5, // Sahara, Arabia, Iran, Thar
            31.0..37.5 to -118.0..-109.0, 26.0..32.0 to -112.0..-103.0, // Mojave, Sonora and Chihuahua
            -31.0..-20.0 to 120.0..142.0, -28.0..-17.0 to 12.5..20.5, -29.0..-18.0 to -71.0..-68.0, // Australia, Namib and Kalahari, Atacama
        )
    }
}
