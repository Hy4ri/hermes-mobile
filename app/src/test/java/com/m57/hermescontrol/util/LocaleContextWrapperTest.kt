package com.m57.hermescontrol.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class LocaleContextWrapperTest {
    @Test
    fun systemReturnsDeviceDefault() {
        assertEquals(Locale.getDefault(), LocaleContextWrapper.localeForCode("system"))
    }

    @Test
    fun emptyReturnsDeviceDefault() {
        assertEquals(Locale.getDefault(), LocaleContextWrapper.localeForCode(""))
    }

    @Test
    fun bareLanguageCode() {
        val locale = LocaleContextWrapper.localeForCode("ko")
        assertEquals("ko", locale.language)
        assertEquals("", locale.country)
    }

    @Test
    fun japaneseLanguageCode() {
        assertEquals("ja", LocaleContextWrapper.localeForCode("ja").language)
    }

    @Test
    fun italianLanguageCode() {
        val locale = LocaleContextWrapper.localeForCode("it")
        assertEquals("it", locale.language)
        assertEquals("", locale.country)
    }

    @Test
    fun spanishLanguageCode() {
        val locale = LocaleContextWrapper.localeForCode("es")
        assertEquals("es", locale.language)
        assertEquals("", locale.country)
    }

    @Test
    fun germanLanguageCode() {
        val locale = LocaleContextWrapper.localeForCode("de")
        assertEquals("de", locale.language)
        assertEquals("", locale.country)
    }

    @Test
    fun russianLanguageCode() {
        val locale = LocaleContextWrapper.localeForCode("ru")
        assertEquals("ru", locale.language)
        assertEquals("", locale.country)
        // values-ru resolution depends on the exact language tag, not just the language.
        assertEquals("ru", locale.toLanguageTag())
    }

    @Test
    fun regionSeparator_r() {
        val locale = LocaleContextWrapper.localeForCode("zh-rCN")
        assertEquals("zh", locale.language)
        assertEquals("CN", locale.country)
    }

    @Test
    fun regionSeparator_hyphen() {
        val locale = LocaleContextWrapper.localeForCode("pt-BR")
        assertEquals("pt", locale.language)
        assertEquals("BR", locale.country)
    }

    @Test
    fun newPickerLocalesKeepTheirLanguageTags() {
        for (tag in listOf("fr", "id", "pt-BR", "zh-Hant")) {
            assertEquals(tag, LocaleContextWrapper.localeForCode(tag).toLanguageTag())
        }
        assertEquals("Hant", LocaleContextWrapper.localeForCode("zh-Hant").script)
    }

    @Test
    fun regionSeparator_underscore() {
        val locale = LocaleContextWrapper.localeForCode("en_US")
        assertEquals("en", locale.language)
        assertEquals("US", locale.country)
    }
}
