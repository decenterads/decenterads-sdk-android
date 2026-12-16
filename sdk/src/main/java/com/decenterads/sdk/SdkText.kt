package com.decenterads.sdk

import android.content.res.Resources

/** The SDK's own texts in Russian and English, following the device language. */
internal object SdkText {
    private val ru = mapOf(
        "ad" to "Реклама", "close" to "Закрыть", "skip_in" to "Пропуск через %d", "learn_more" to "Подробнее", "done" to "Готово",
        "why_title" to "Почему эта реклама?",
        "why_intro" to "Эту рекламу подобрали по данным ниже. Больше ничего о вас не передавалось.",
        "advertiser" to "Рекламодатель", "test_ad" to "Тестовая реклама", "data" to "Данные, использованные для подбора",
        "personal_on" to "Персонализация включена: реклама может подбираться по рекламному идентификатору. Изменить: Настройки → Google → Реклама.",
        "personal_off" to "Персонализация выключена: реклама подбирается без вашего рекламного идентификатора.",
        "report" to "Пожаловаться на рекламу", "report_title" to "Что не так с рекламой?", "report_thanks" to "Спасибо! Мы проверим эту рекламу.",
        "report_failed" to "Не удалось отправить жалобу. Попробуйте позже.", "cancel" to "Отмена",
        "reward_close_title" to "Закрыть видео?", "reward_close_text" to "Награда будет начислена только после полного просмотра.",
        "keep_watching" to "Смотреть дальше", "close_anyway" to "Закрыть", "pod_counter" to "Реклама %1${'$'}d из %2${'$'}d",
        "r.offensive" to "Оскорбительная", "r.sexual" to "Сексуальный контент", "r.age_inappropriate" to "Не подходит по возрасту",
        "r.misleading" to "Вводит в заблуждение", "r.malware" to "Вредоносная или перенаправляет", "r.too_loud" to "Слишком громкая", "r.other" to "Другое",
        "t.app" to "Приложение", "t.format" to "Формат", "t.device" to "Устройство", "t.os" to "Система", "t.language" to "Язык",
        "t.connection" to "Подключение", "t.ip" to "IP-адрес (примерный регион)", "t.timezone" to "Часовой пояс", "t.precise_location" to "Точная геопозиция",
        "t.advertising_id" to "Рекламный идентификатор (GAID)", "t.keywords" to "Ключевые слова", "t.privacy" to "Правила конфиденциальности",
        "yes" to "да", "no" to "нет",
    )
    private val en = mapOf(
        "ad" to "Ad", "close" to "Close", "skip_in" to "Skip in %d", "learn_more" to "Learn more", "done" to "Done",
        "why_title" to "Why this ad?",
        "why_intro" to "This ad was chosen using the data below. Nothing else about you was shared.",
        "advertiser" to "Advertiser", "test_ad" to "Test ad", "data" to "Data used to choose this ad",
        "personal_on" to "Personalisation is on: ads may be chosen using your advertising ID. Change it in Settings → Google → Ads.",
        "personal_off" to "Personalisation is off: ads are chosen without your advertising ID.",
        "report" to "Report this ad", "report_title" to "What is wrong with this ad?", "report_thanks" to "Thank you. We will review this ad.",
        "report_failed" to "The report could not be sent. Please try again later.", "cancel" to "Cancel",
        "reward_close_title" to "Close the video?", "reward_close_text" to "The reward is given only after the whole video.",
        "keep_watching" to "Keep watching", "close_anyway" to "Close", "pod_counter" to "Ad %1${'$'}d of %2${'$'}d",
        "r.offensive" to "Offensive", "r.sexual" to "Sexual content", "r.age_inappropriate" to "Not appropriate for my age",
        "r.misleading" to "Misleading", "r.malware" to "Malware or redirect", "r.too_loud" to "Too loud", "r.other" to "Other",
        "t.app" to "App", "t.format" to "Format", "t.device" to "Device", "t.os" to "System", "t.language" to "Language",
        "t.connection" to "Connection", "t.ip" to "IP address (approximate region)", "t.timezone" to "Time zone", "t.precise_location" to "Precise location",
        "t.advertising_id" to "Advertising ID (GAID)", "t.keywords" to "Keywords", "t.privacy" to "Privacy rules",
        "yes" to "yes", "no" to "no",
    )

    private val isRussian: Boolean
        get() = Resources.getSystem().configuration.locales[0]?.language == "ru"

    fun t(key: String): String = (if (isRussian) ru[key] else en[key]) ?: en[key] ?: key

    fun value(v: String): String = if (v == "yes" || v == "no") t(v) else v
}
