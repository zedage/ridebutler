package io.github.zedage.ridebutler.app

import android.content.res.Resources
import java.util.Locale

/** The countries by their English name, as in the map files. */
private val COUNTRIES by lazy { Locale.getISOCountries().map(::country).associateBy { it.getDisplayCountry(Locale.ENGLISH) } }

private fun country(code: String) = Locale.Builder().setRegion(code).build()

/** The name of a map in the language of the app. Android knows the countries, any other name stays as it is. */
fun mapName(resources: Resources, name: String): String =
    COUNTRIES[name]?.getDisplayCountry(Locale.forLanguageTag(resources.getString(R.string.language))) ?: name
