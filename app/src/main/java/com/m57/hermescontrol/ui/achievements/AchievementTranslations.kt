package com.m57.hermescontrol.ui.achievements

/**
 * Curated Russian translations for gateway achievement content (hermes-achievements plugin).
 *
 * The gateway serves names, descriptions, categories, tiers and criteria in English. When the
 * app locale is Russian, [AchievementLocale] swaps in these translations — keyed by stable
 * achievement id or EN string — and falls back to the server string for anything unknown.
 */

internal data class AchievementRu(
    val name: String,
    val description: String?,
)

internal val ACHIEVEMENT_RU: Map<String, AchievementRu> =
    mapOf(
        "let_him_cook" to
            AchievementRu(
                "Дай ему разогнаться",
                "Позволь Hermes прогнать серьёзную автономную цепочку инструментов за одну сессию.",
            ),
        "autonomous_avalanche" to
            AchievementRu(
                "Автономная лавина",
                "Накопить лавину вызовов инструментов Hermes за все сессии.",
            ),
        "toolchain_maxxer" to
            AchievementRu(
                "Максер тулчейна",
                "Использовать широкий набор разных инструментов Hermes за одну сессию.",
            ),
        "full_send" to AchievementRu("Полный газ", "Терминал, файлы и веб/браузер — всё в одном реальном прогоне."),
        "subagent_commander" to AchievementRu("Командир субагентов", "Координировать делегированную работу агентов."),
        "background_process_enjoyer" to
            AchievementRu(
                "Любитель фоновых процессов",
                "Запустить или управлять достаточным числом долгоживущих процессов, чтобы заслужить это звание.",
            ),
        "cron_necromancer" to AchievementRu("Некромант Cron", "Поднимать автономные задачи по расписанию из мёртвых."),
        "red_text_connoisseur" to
            AchievementRu(
                "Ценитель красного текста",
                "Встретить достаточно ошибок, чтобы выработать вкус к красному тексту.",
            ),
        "stack_trace_sommelier" to
            AchievementRu(
                "Сомелье трейсбэков",
                "Дегустировать трейсбэки сетами, а не по глотку.",
            ),
        "actually_read_the_logs" to
            AchievementRu(
                "Наконец-то прочитал логи",
                "Несколько раз заглянуть в логи вместо догадок.",
            ),
        "port_3000_taken" to
            AchievementRu(
                "Порт 3000 занят",
                "Столько раз столкнуться с конфликтом портов дев-сервера, чтобы онеметь.",
            ),
        "permission_denied_any_percent" to AchievementRu("Отказ в правах, любой %", "Спидран в стены «нет прав»."),
        "dependency_hell_tourist" to
            AchievementRu(
                "Турист в аду зависимостей",
                "Установка пакетов падает — и жизнь каким-то образом продолжается.",
            ),
        "the_fix_was_restarting" to
            AchievementRu(
                "Лечилось перезапуском",
                "Перезапуск после достаточного числа кластеров ошибок — уже техника.",
            ),
        "forgot_the_env_var" to
            AchievementRu(
                "Забыл переменную окружения",
                "Авторизация или конфигурация сорвались из-за пропущенной переменной окружения.",
            ),
        "yaml_colon_incident" to AchievementRu("Инцидент с двоеточием в YAML", "Синтаксис конфигурации бьёт в ответ."),
        "docker_name_collision" to AchievementRu("Коллизия имён Docker", "Имя контейнера уже существует. Разумеется."),
        "supposed_to_be_quick" to
            AchievementRu(
                "Это должно было быть быстрым",
                "Маленькая просьба превращается в целую экспедицию.",
            ),
        "one_more_small_change" to
            AchievementRu(
                "Ещё одна мелочь",
                "Столько правок файлов за сессию, что «мелочь» теряет смысл.",
            ),
        "vibe_architect" to AchievementRu("Архитектор вайба", "Зацепить много частей проекта за одну сессию."),
        "pixel_goblin" to
            AchievementRu(
                "Гоблин пикселей",
                "Упорно заниматься фронтендом, CSS, SVG или визуальной доводкой.",
            ),
        "ship_first_ask_later" to
            AchievementRu(
                "Сначала залей, потом спроси",
                "Активность в git после серьёзной цепочки инструментов.",
            ),
        "css_exorcist" to AchievementRu("Экзорцист CSS", "Изгонять демонов стилизации из интерфейса."),
        "one_character_fix" to
            AchievementRu(
                "Правка в один символ",
                "Крошечная правка после кучи ошибок. Больно. Красиво.",
            ),
        "skillsmith" to
            AchievementRu("Кузнец навыков", "Работать с навыками Hermes достаточно, чтобы оставить отпечатки."),
        "skill_issue_skill_created" to
            AchievementRu(
                "Проблема в навыке? Навык создан.",
                "Создавать или править постоянные процедуры вместо повторения.",
            ),
        "memory_keeper" to
            AchievementRu(
                "Хранитель памяти",
                "Сохранять долговечные знания через memory или Mnemosyne.",
            ),
        "memory_palace" to AchievementRu("Дворец памяти", "Создать внушительный след долговечной памяти."),
        "context_dragon" to
            AchievementRu(
                "Дракон контекста",
                "Несколько раз упереться в сжатие, огромный контекст или нехватку токенов.",
            ),
        "gateway_dweller" to AchievementRu("Житель шлюза", "Жить процессами Hermes через шлюз."),
        "plugin_goblin" to
            AchievementRu(
                "Гоблин плагинов",
                "Использовать или разрабатывать плагины так, что дашборд это заметит.",
            ),
        "rollback_wizard" to
            AchievementRu("Волшебник отката", "Призвать магию отката/восстановления контрольной точки."),
        "rabbit_hole_certified" to
            AchievementRu(
                "Сертификат кроличьей норы",
                "Найти или извлечь столько веб-контента, чтобы заслужить статус исследовательской спирали.",
            ),
        "citation_goblin" to
            AchievementRu(
                "Гоблин цитат",
                "Извлечь столько веб-страниц, чтобы стать крошечным библиотекарем.",
            ),
        "docs_archaeologist" to AchievementRu("Археолог документации", "Снова и снова копать источники документации."),
        "browser_possession" to
            AchievementRu(
                "Одержимость браузером",
                "Неоднократно вселяться в браузер через автоматизацию.",
            ),
        "terminal_goblin" to AchievementRu("Гоблин терминала", "Провести немало времени в шелле."),
        "patch_wizard" to AchievementRu("Волшебник патчей", "Подчинять файлы своей воле точечными патчами."),
        "file_archaeologist" to
            AchievementRu("Археолог файлов", "Копать файловую систему постоянным чтением и поиском."),
        "image_whisperer" to
            AchievementRu(
                "Шептун изображений",
                "Столько раз использовать генерацию или анализ изображений, чтобы заниматься визуальной работой.",
            ),
        "voice_of_the_machine" to
            AchievementRu(
                "Голос машины",
                "Несколько раз использовать синтез речи или голосовые инструменты.",
            ),
        "model_hopper" to
            AchievementRu(
                "Прыгун по моделям",
                "Столько раз переключать или осматривать провайдеры/модели, что стало привычкой.",
            ),
        "openrouter_enjoyer" to
            AchievementRu(
                "Любитель OpenRouter",
                "Несколько раз направлять работу моделей через OpenRouter.",
            ),
        "codex_conjurer" to
            AchievementRu(
                "Заклинатель Codex",
                "Призывать помощь в стиле Codex так часто, чтобы это стало ритуалом.",
            ),
        "multi_model_mage" to
            AchievementRu(
                "Маг нескольких моделей",
                "Использовать настоящий разброс разных имён моделей в истории Hermes.",
            ),
        "five_model_flight" to
            AchievementRu(
                "Полёт пяти моделей",
                "Попробовать минимум пять разных LLM вместо женитьбы на первой ответившей.",
            ),
        "provider_polyglot" to
            AchievementRu(
                "Полиглот провайдеров",
                "Использовать модели разных провайдеров в истории Hermes.",
            ),
        "model_sommelier" to
            AchievementRu(
                "Сомелье моделей",
                "Надегустировать столько разговоров моделей/провайдеров, чтобы выработать предпочтения.",
            ),
        "claude_confidant" to
            AchievementRu(
                "Поверенный Claude",
                "Несколько раз привносить рассуждения в стиле Claude в рабочий процесс.",
            ),
        "gemini_cartographer" to
            AchievementRu(
                "Картограф Gemini",
                "Нанести на карту столько Gemini-процессов, чтобы знать местность.",
            ),
        "open_weights_pilgrim" to
            AchievementRu(
                "Паломник открытых весов",
                "Реально поболтать с локальными/открытыми моделями — подтверждают метаданные сессий Hermes.",
            ),
        "toolset_cartographer" to
            AchievementRu(
                "Картограф наборов инструментов",
                "Осознанно ориентироваться в наборах инструментов Hermes, а не видеть в них сплошное пятно.",
            ),
        "config_surgeon" to
            AchievementRu(
                "Хирург конфигурации",
                "Оперировать настоящими конфигами, манифестами, env-файлами и настройками дашборда, не дрогнув.",
            ),
        "rebase_acrobat" to
            AchievementRu(
                "Акробат rebase",
                "Проводить настоящую хирургию git-истории: rebase, конфликты, merge, fetch, push.",
            ),
        "test_suite_tamer" to
            AchievementRu(
                "Укротитель тестов",
                "Запустить столько проверочных команд, чтобы зелёный текст стал частью ритуала.",
            ),
        "screenshot_hunter" to
            AchievementRu(
                "Охотник за скриншотами",
                "Захватывать, осматривать и доводить визуальные доказательства вместо банального «оно работает».",
            ),
        "marathon_operator" to AchievementRu("Марафонец", "Накопить основательное число сессий Hermes."),
        "weekend_warrior" to
            AchievementRu(
                "Воин выходного дня",
                "Запускать Hermes по выходным столько раз, чтобы это стало образом жизни.",
            ),
        "night_shift_operator" to AchievementRu("Ночной оператор", "Несколько раз запустить сессии в часы гремлинов."),
        "cache_hit_appreciator" to
            AchievementRu(
                "Ценитель попаданий кэша",
                "Заметить или извлечь пользу из поведения промпт-кэша.",
            ),
    )

/** EN category string -> RU label. */
internal val CATEGORY_RU: Map<String, String> =
    mapOf(
        "Agent Autonomy" to "Автономность агента",
        "Debugging Chaos" to "Хаос отладки",
        "Vibe Coding" to "Вайб-кодинг",
        "Hermes Native" to "Нативное для Hermes",
        "Research/Web" to "Исследование/веб",
        "Tool Mastery" to "Мастерство инструментов",
        "Model Lore" to "Лор моделей",
        "Lifestyle" to "Образ жизни",
    )

/** EN tier name -> RU label. */
internal val TIER_RU: Map<String, String> =
    mapOf(
        "Copper" to "Бронза",
        "Silver" to "Серебро",
        "Gold" to "Золото",
        "Diamond" to "Алмаз",
        "Olympian" to "Олимпиец",
    )

/** EN metric phrase -> RU phrase, used to localize achievement criteria strings. */
internal val METRIC_LABEL_RU: Map<String, String> =
    mapOf(
        "tool calls in one session" to "вызовов инструментов за одну сессию",
        "distinct Hermes tools used in one session" to "разных инструментов Hermes за одну сессию",
        "terminal calls in one session" to "вызовов терминала за одну сессию",
        "file/search/patch calls in one session" to "вызовов файлов/поиска/патчей за одну сессию",
        "web search/extract or browser calls in one session" to "веб-поиска/извлечения или браузера за одну сессию",
        "messages in one session" to "сообщений за одну сессию",
        "files touched in one session" to "файлов, тронутых за одну сессию",
        "lifetime delegate_task calls" to "вызовов delegate_task за всё время",
        "lifetime background process operations" to "операций фоновых процессов за всё время",
        "lifetime scheduled-job operations" to "операций задач по расписанию за всё время",
        "error/failed/traceback messages observed" to "наблюдавшихся ошибок/сбоев/трейсбэков",
        "traceback or exception mentions" to "упоминаний трейсбэков или исключений",
        "log inspections" to "просмотров логов",
        "dev-server port conflict detections" to "обнаруженных конфликтов портов дев-сервера",
        "permission-denied errors" to "ошибок «нет прав»",
        "package-install failures" to "сбоев установки пакетов",
        "successful package installs after package work" to "успешных установок пакетов после пакетных работ",
        "restart/reload actions after error clusters" to "перезапусков/перезагрузок после кластеров ошибок",
        "missing auth/config/environment-variable events" to
            "событий нехватки авторизации/конфига/переменных окружения",
        "YAML/config parse incidents" to "инцидентов разбора YAML/конфига",
        "Docker/container-name conflicts" to "конфликтов имён Docker/контейнеров",
        "frontend/CSS/SVG/React activity mentions" to "упоминаний фронтенда/CSS/SVG/React",
        "CSS, styling, Tailwind, or className activity" to "активности CSS, стилей, Tailwind или className",
        "git workflow commands" to "команд git-процессов",
        "tiny typo-style fixes after error clusters" to "крошечных правок опечаток после кластеров ошибок",
        "Hermes skill mentions or tool use" to "упоминаний навыков Hermes или использования инструментов",
        "skill_manage create/patch/delete operations" to "операций skill_manage (создание/правка/удаление)",
        "memory or Mnemosyne tool events" to "событий инструментов memory или Mnemosyne",
        "durable memory writes" to "записей долговечной памяти",
        "context, compression, token, or cache-pressure mentions" to
            "упоминаний контекста, сжатия, токенов или давления кэша",
        "gateway/API/chat-platform activity" to "активности шлюза/API/чат-платформ",
        "dashboard plugin development or usage signals" to "сигналов разработки или использования плагинов дашборда",
        "rollback/checkpoint recovery mentions" to "упоминаний отката/восстановления контрольных точек",
        "documentation/README/docs activity" to "активности документации/README",
        "model/provider-related activity" to "активности, связанной с моделями/провайдерами",
        "OpenRouter mentions" to "упоминаний OpenRouter",
        "Codex mentions" to "упоминаний Codex",
        "prompt-cache/cache-hit mentions" to "упоминаний промпт-кэша/попаданий кэша",
        "lifetime web_search/web_extract calls" to "вызовов web_search/web_extract за всё время",
        "lifetime web_extract calls" to "вызовов web_extract за всё время",
        "lifetime browser automation calls" to "вызовов автоматизации браузера за всё время",
        "lifetime Hermes tool calls" to "вызовов инструментов Hermes за всё время",
        "lifetime terminal calls" to "вызовов терминала за всё время",
        "lifetime targeted patch edits" to "точечных правок патчами за всё время",
        "lifetime read_file/search_files calls" to "вызовов read_file/search_files за всё время",
        "image generation or vision tool calls" to "вызовов генерации изображений или зрения",
        "text-to-speech or voice tool calls" to "вызовов синтеза речи или голосовых инструментов",
        "distinct model names seen in session metadata" to "разных имён моделей в метаданных сессий",
        "distinct model providers inferred from session metadata" to "разных провайдеров моделей из метаданных сессий",
        "Claude/Anthropic model mentions" to "упоминаний моделей Claude/Anthropic",
        "Gemini/Google model mentions" to "упоминаний моделей Gemini/Google",
        "local/open-weight model mentions" to "упоминаний локальных/открытых моделей",
        "Hermes sessions whose model metadata is local/open-weight" to
            "сессий Hermes с локальными/открытыми моделями в метаданных",
        "toolset or tool-family mentions" to "упоминаний наборов или семейств инструментов",
        "configuration/environment/manifest activity" to "активности конфигурации/окружения/манифестов",
        "git history operations such as rebase, merge, fetch, push, or tag" to
            "операций git-истории: rebase, merge, fetch, push или теги",
        "test/check/verification command mentions" to "упоминаний тестов/проверок/верификации",
        "screenshot, Playwright, PNG, or vision-inspection activity" to
            "активности скриншотов, Playwright, PNG или визуальной проверки",
        "release, version, publish, or git tag events" to "событий релизов, версий, публикации или git-тегов",
        "Hermes sessions" to "сессий Hermes",
        "sessions started on weekends" to "сессий, начатых по выходным",
        "sessions started late night or before dawn" to "сессий, начатых поздней ночью или перед рассветом",
    )

private val METRIC_LABEL_RU_BY_LENGTH: List<Map.Entry<String, String>> =
    METRIC_LABEL_RU.entries.sortedByDescending { it.key.length }

private const val CRITERIA_SECRET_EN =
    "Secret: exact requirement hidden until Hermes sees the first matching signal. " +
        "Keep using Hermes across debugging, tools, memory, skills, plugins, and model workflows to reveal it."

private const val CRITERIA_SECRET_RU =
    "Секрет: точное условие скрыто, пока Hermes не увидит первый совпадающий сигнал. " +
        "Продолжайте использовать Hermes в отладке, инструментах, памяти, навыках, " +
        "плагинах и моделях — и оно откроется."

internal class AchievementLocale(
    private val ru: Boolean,
) {
    fun name(
        id: String,
        fallback: String,
    ): String = if (ru) ACHIEVEMENT_RU[id]?.name ?: fallback else fallback

    fun description(
        id: String,
        fallback: String?,
    ): String? = if (ru) ACHIEVEMENT_RU[id]?.description ?: fallback else fallback

    fun category(fallback: String?): String? = if (ru) fallback?.let { CATEGORY_RU[it] } ?: fallback else fallback

    fun tier(fallback: String?): String? = if (ru) fallback?.let { TIER_RU[it] } ?: fallback else fallback

    fun criteria(fallback: String?): String? {
        if (!ru || fallback == null) return fallback
        return localizeCriteria(fallback) ?: fallback
    }

    /**
     * Applies the known criteria substitutions in order and returns the localized string, or
     * null when nothing matched so the caller can keep the original EN text.
     */
    private fun localizeCriteria(s: String): String? {
        var result = s
        result = result.replace(CRITERIA_SECRET_EN, CRITERIA_SECRET_RU)
        result = result.replace("Tier ladder: ", "Ступени: ")
        result =
            result.replace(
                "Requirement: use Hermes in the matching workflow.",
                "Условие: используйте Hermes в подходящем рабочем процессе.",
            )
        result =
            result.replace(
                "Requirement: complete the matching Hermes behavior.",
                "Условие: завершите соответствующее поведение Hermes.",
            )
        result = result.replace("Requirement: ", "Условие: ")
        // Longest metric labels first: a short label must not clobber a longer one.
        for ((en, ruLabel) in METRIC_LABEL_RU_BY_LENGTH) {
            result = result.replace(en, ruLabel)
        }
        for ((en, ruTier) in TIER_RU) {
            result = result.replace(en, ruTier)
        }
        return result.takeIf { it != s }
    }
}
