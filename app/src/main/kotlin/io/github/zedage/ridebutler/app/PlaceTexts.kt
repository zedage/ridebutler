package io.github.zedage.ridebutler.app

import android.content.res.Resources
import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.OpeningHours
import io.github.zedage.ridebutler.core.Place
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

private val KINDS = mapOf(
    "restaurant" to R.string.kind_restaurant,
    "fast_food" to R.string.kind_fast_food,
    "cafe" to R.string.kind_cafe,
    "supermarket" to R.string.kind_supermarket,
    "convenience" to R.string.kind_convenience,
    "bakery" to R.string.kind_bakery,
    "hotel" to R.string.kind_hotel,
    "guest_house" to R.string.kind_guest_house,
    "motel" to R.string.kind_motel,
    "hostel" to R.string.kind_hostel,
    "camp_site" to R.string.kind_camp_site,
    "alpine_hut" to R.string.kind_alpine_hut,
)

/** The frequent values of the tag "cuisine" in OpenStreetMap. Rare ones are left out instead of shown in English. */
private val KITCHENS = mapOf(
    "italian_pizza" to R.string.kitchen_pizza,
    "pizza" to R.string.kitchen_pizza,
    "regional" to R.string.kitchen_regional,
    "local" to R.string.kitchen_regional,
    "traditional" to R.string.kitchen_regional,
    "italian" to R.string.kitchen_italian,
    "burger" to R.string.kitchen_burger,
    "hamburger" to R.string.kitchen_burger,
    "kebab" to R.string.kitchen_kebab,
    "doner" to R.string.kitchen_kebab,
    "french" to R.string.kitchen_french,
    "brasserie" to R.string.kitchen_french,
    "german" to R.string.kitchen_german,
    "asian" to R.string.kitchen_asian,
    "sandwich" to R.string.kitchen_sandwich,
    "bagel" to R.string.kitchen_sandwich,
    "chinese" to R.string.kitchen_chinese,
    "sushi" to R.string.kitchen_sushi,
    "greek" to R.string.kitchen_greek,
    "ice_cream" to R.string.kitchen_ice_cream,
    "japanese" to R.string.kitchen_japanese,
    "ramen" to R.string.kitchen_japanese,
    "indian" to R.string.kitchen_indian,
    "turkish" to R.string.kitchen_turkish,
    "vietnamese" to R.string.kitchen_vietnamese,
    "thai" to R.string.kitchen_thai,
    "chicken" to R.string.kitchen_chicken,
    "fish" to R.string.kitchen_fish,
    "seafood" to R.string.kitchen_fish,
    "fish_and_chips" to R.string.kitchen_fish,
    "cake" to R.string.kitchen_cake,
    "pastry" to R.string.kitchen_cake,
    "dessert" to R.string.kitchen_cake,
    "international" to R.string.kitchen_international,
    "steak" to R.string.kitchen_steak,
    "steak_house" to R.string.kitchen_steak,
    "crepe" to R.string.kitchen_crepe,
    "pancake" to R.string.kitchen_crepe,
    "pasta" to R.string.kitchen_pasta,
    "breakfast" to R.string.kitchen_breakfast,
    "brunch" to R.string.kitchen_breakfast,
    "salad" to R.string.kitchen_salad,
    "mexican" to R.string.kitchen_mexican,
    "tacos" to R.string.kitchen_mexican,
    "tex_mex" to R.string.kitchen_mexican,
    "mediterranean" to R.string.kitchen_mediterranean,
    "american" to R.string.kitchen_american,
    "grill" to R.string.kitchen_grill,
    "barbecue" to R.string.kitchen_grill,
    "fries" to R.string.kitchen_fries,
    "friture" to R.string.kitchen_fries,
    "arab" to R.string.kitchen_arab,
    "lebanese" to R.string.kitchen_arab,
    "syrian" to R.string.kitchen_arab,
    "korean" to R.string.kitchen_korean,
    "spanish" to R.string.kitchen_spanish,
    "tapas" to R.string.kitchen_spanish,
    "heuriger" to R.string.kitchen_wine_tavern,
    "buschenschank" to R.string.kitchen_wine_tavern,
    "bavarian" to R.string.kitchen_bavarian,
    "austrian" to R.string.kitchen_austrian,
    "sausage" to R.string.kitchen_sausage,
    "hot_dog" to R.string.kitchen_sausage,
    "fine_dining" to R.string.kitchen_fine_dining,
    "piadina" to R.string.kitchen_piadina,
    "african" to R.string.kitchen_african,
    "moroccan" to R.string.kitchen_moroccan,
    "poke" to R.string.kitchen_poke,
    "noodle" to R.string.kitchen_noodle,
    "balkan" to R.string.kitchen_balkan,
    "croatian" to R.string.kitchen_balkan,
    "portuguese" to R.string.kitchen_portuguese,
    "french_tacos" to R.string.kitchen_french_tacos,
    "czech" to R.string.kitchen_czech,
    "danish" to R.string.kitchen_danish,
)

private fun Resources.locale() = Locale.forLanguageTag(getString(R.string.language))

/** What a place is: "Italian, Pizza" or "Restaurant", "Hotel ★★★". Null if there is nothing more to say, as for fuel. */
fun kindText(resources: Resources, place: Place): String? {
    val kitchens = place.cuisine?.split(';').orEmpty().mapNotNull(KITCHENS::get).distinct().take(2)
    if (kitchens.isNotEmpty()) return kitchens.joinToString { resources.getString(it) }
    val kind = KINDS[place.kind]?.let(resources::getString) ?: return null
    return place.stars?.let { "$kind ${"★".repeat(it)}" } ?: kind
}

/** Whether a place is open. Null if not known. Not for fuel: many stations have a machine that nobody has entered. */
fun openText(resources: Resources, place: Place, hours: OpeningHours?, now: LocalDateTime): String? {
    if (place.category == Category.FUEL || hours == null) return null
    val today = now.dayOfWeek.ordinal
    return when (val state = hours.at(today, now.hour * 60 + now.minute)) {
        OpeningHours.State.Unknown -> null
        is OpeningHours.State.Open -> state.until?.let { resources.getString(R.string.open_until, clock(it)) } ?: resources.getString(R.string.open_now)
        is OpeningHours.State.Closed -> {
            val day = state.day
            val minute = state.minute
            when {
                day == null || minute == null -> resources.getString(R.string.closed_now)
                // The same day in a week needs its name too
                day == today && minute > now.hour * 60 + now.minute -> resources.getString(R.string.closed_until, clock(minute))
                else -> resources.getString(R.string.closed_until_day, dayName(resources, day), clock(minute))
            }
        }
    }
}

/** The hours of a week, one line for days that are the same. */
fun weekTexts(resources: Resources, hours: OpeningHours): List<String> =
    if (hours.isAlways) listOf(resources.getString(R.string.open_always)) else hours.days().map { d ->
        val days = if (d.first == d.last) dayName(resources, d.first) else "${dayName(resources, d.first)}–${dayName(resources, d.last)}"
        val times = d.spans.joinToString { s -> s.to?.let { "${clock(s.from)}–${clock(it, true)}" } ?: resources.getString(R.string.hours_from, clock(s.from)) }
        "$days  ${times.ifEmpty { resources.getString(R.string.closed_now) }}"
    }

private fun dayName(resources: Resources, day: Int) = DayOfWeek.of(day + 1).getDisplayName(TextStyle.SHORT_STANDALONE, resources.locale()).removeSuffix(".")

private fun clock(minute: Int, isEnd: Boolean = false) =
    if (isEnd && minute == OpeningHours.DAY) "24:00" else "%02d:%02d".format(Locale.ROOT, minute / 60 % 24, minute % 60)
