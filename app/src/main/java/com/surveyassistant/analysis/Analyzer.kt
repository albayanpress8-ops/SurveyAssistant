package com.surveyassistant.analysis

enum class QuestionType { OPEN_ENDED, SINGLE_CHOICE, MULTI_CHOICE, SCALE, ATTENTION_CHECK, UNKNOWN }

enum class PauseReason { MANUAL, CAPTCHA, SENSITIVE, LOW_OCR, INCOMPLETE, UNCERTAIN }

data class Analysis(
    val question: String,
    val type: QuestionType,
    val choices: List<String>,
    val instructions: List<String>,
    val personal: Boolean,
    val cleanText: String,
    val pause: PauseReason?
)

/** Local, rule-based first pass. Pure Kotlin so it can be unit tested without a device. */
object Analyzer {
    private val captcha = Regex(
        "captcha|not a robot|verify(ing)? (that )?(you are|you're|you’re) (a )?human|" +
            "select all (images|squares)|press (and|&) hold|security check",
        RegexOption.IGNORE_CASE
    )
    private val sensitive = Regex(
        "\\bpassword\\b|card number|\\bcvv\\b|\\bcvc\\b|social security|\\biban\\b|one[- ]time (code|password)",
        RegexOption.IGNORE_CASE
    )
    private val instruction = Regex(
        "(please |kindly )?\\b(select|choose|pick|mark|click|tick|type|enter)\\b.*|.*\\b(for quality|attention check|to show (that )?you are (reading|paying attention))\\b.*",
        RegexOption.IGNORE_CASE
    )
    private val attention = Regex(
        "for quality|attention check|paying attention|you are reading|" +
            "(select|choose|pick|mark)\\s+[\"'“]?(strongly|somewhat|neither|the colou?r|option (number )?\\w+)",
        RegexOption.IGNORE_CASE
    )
    private val openEnded = Regex(
        "what do you think|why |describe|in your own words|comes to mind|please (explain|tell)|could .* improve|how would you describe",
        RegexOption.IGNORE_CASE
    )
    private val personalWords = Regex(
        "\\b(you|your)\\b",
        RegexOption.IGNORE_CASE
    )
    private val scaleWords = Regex(
        "^(strongly |somewhat )?(agree|disagree)$|^neither agree nor disagree$|^(very |somewhat )(likely|unlikely|satisfied|dissatisfied)$",
        RegexOption.IGNORE_CASE
    )
    private val navigation = Regex("^(next|back|continue|submit|previous|\\d{1,3}%)$", RegexOption.IGNORE_CASE)
    private val urlOrClock = Regex("^(https?://\\S+|www\\.\\S+|\\d{1,2}:\\d{2}.*)$", RegexOption.IGNORE_CASE)

    fun redact(text: String): String = text
        .replace(Regex("[\\w.+-]+@[\\w-]+\\.[\\w.-]+"), "[email]")
        .replace(Regex("\\+?\\d(?:[ -]?\\d){6,}"), "[number]")

    fun analyze(raw: String): Analysis {
        if (captcha.containsMatchIn(raw)) return paused(PauseReason.CAPTCHA)
        if (sensitive.containsMatchIn(raw)) return paused(PauseReason.SENSITIVE)

        val lines = redact(raw).lines().map { it.trim() }
            .filter { it.length > 1 && !navigation.matches(it) && !urlOrClock.matches(it) }
        if (lines.isEmpty()) return paused(PauseReason.INCOMPLETE)

        val instructions = lines.filter { instruction.matches(it) }
        var end = lines.indexOfFirst { it.endsWith("?") }
        if (end < 0) end = lines.indexOfFirst { openEnded.containsMatchIn(it) }
        if (end < 0) end = lines.indexOfFirst { instruction.matches(it) }

        // OCR splits long questions over lines: join the lines that lead into the end line.
        var start = end
        while (start > 0 && !lines[start - 1].endsWith(".") && !lines[start - 1].endsWith("?") &&
            lines[start - 1].length > 25
        ) start--
        val question = if (end < 0) "" else lines.subList(start, end + 1).joinToString(" ")

        val choices = if (end < 0) emptyList() else
            lines.drop(end + 1).filter { it.length <= 60 && it !in instructions }.take(20)

        val joined = lines.joinToString(" ")
        val type = when {
            attention.containsMatchIn(joined) -> QuestionType.ATTENTION_CHECK
            choices.count { scaleWords.matches(it) } >= 2 -> QuestionType.SCALE
            joined.contains("select all", true) -> QuestionType.MULTI_CHOICE
            choices.size >= 2 -> QuestionType.SINGLE_CHOICE
            openEnded.containsMatchIn(question) -> QuestionType.OPEN_ENDED
            else -> QuestionType.UNKNOWN
        }
        return Analysis(
            question, type, choices, instructions,
            personalWords.containsMatchIn(question) || type == QuestionType.OPEN_ENDED,
            lines.joinToString("\n"),
            if (question.isBlank()) PauseReason.INCOMPLETE else null
        )
    }

    private fun paused(reason: PauseReason) =
        Analysis("", QuestionType.UNKNOWN, emptyList(), emptyList(), false, "", reason)
}
