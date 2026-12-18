package cc.stkmn.kalplan.extraction

class ReviewParser {
    private val engine = KalPlanExtractionPipeline()
    private val reply = Regex("(?im)^[ \\t]*(?:On .{1,240} wrote:|Am .{1,240} schrieb .{1,240}:|[- ]{2,}(?:Original Message|Ursprüngliche Nachricht)[- ]{2,})[ \\t]*$")
    private val ambiguous = Regex("""\b(?:0?[1-9]|1[0-2])/(?:0?[1-9]|1[0-2])(?:/\d{2,4})?\b""")

    fun extract(input: ExtractionInput, profile: ExtractionProfile? = null): ExtractionResult {
        val current = input.body.substringBeforeReply().lineSequence()
            .filterNot { it.trimStart().startsWith(">") }.joinToString("\n")
        val clean = input.copy(body = current)
        val german = engine.extract(clean, profile)
        val result = if (german.candidates.isEmpty()) {
            engine.extract(clean, profile?.copy(locale = TemporalLocale.EN_GB), fallbackLocale = TemporalLocale.EN_GB)
        } else german
        val issues = result.issues.toMutableList()
        if (ambiguous.containsMatchIn(clean.combined)) {
            issues += ExtractionIssue("date_order", "Check month and day.", IssueSeverity.NEEDS_REVIEW)
        }
        if (current.trim() != input.body.trim() && current.lines() != input.body.lines()) {
            issues += ExtractionIssue("quoted", "Quoted text excluded.", IssueSeverity.NEEDS_REVIEW)
        }
        return result.copy(issues = issues)
    }

    private fun String.substringBeforeReply() = reply.find(this)?.let { substring(0, it.range.first) } ?: this
}
