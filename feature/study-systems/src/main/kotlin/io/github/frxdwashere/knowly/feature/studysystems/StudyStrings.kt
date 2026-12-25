package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry

/**
 * EN/FIL copy for every study-systems surface. Kept as data (not
 * Android resources) so engines/tests and the UI share one catalogue
 * and a missing Filipino string is a compile error, not a fallback.
 * [forTag] accepts the stored DeviceSettings languageTag values
 * ("en" / "fil" / "system" already resolved by the shell).
 */
data class StudyStrings(
    val hubTitle: String, val hubEyebrow: String,
    val exam: String, val examBody: String,
    val cram: String, val cramBody: String,
    val arena: String, val arenaBody: String,
    val focus: String, val focusBody: String,
    val leeches: String, val leechesBody: String,
    val weakSpots: String, val weakSpotsBody: String,
    val tagExplorer: String, val tagExplorerBody: String,
    val questionBank: String, val questionBankBody: String,
    val cardBrowser: String, val cardBrowserBody: String,
    val repairQueue: String, val repairQueueBody: String,
    val learningPath: String, val learningPathBody: String,
    val achievements: String, val stats: String,
    val start: String, val next: String, val previous: String,
    val submitExam: String, val flag: String, val flagged: String,
    val unanswered: String, val correct: String, val incorrect: String,
    val skipped: String, val check: String, val reveal: String,
    val gotIt: String, val missedIt: String, val typeAnswer: String,
    val searchCards: String, val noCards: String, val noCardsBody: String,
    val emptyLibrary: String, val emptyLibraryBody: String,
    val questionOf: String, val timeLeft: String, val livesLeft: String,
    val livesLeftOne: String,
    val combo: String, val score: String, val xpEarned: String,
    val accuracy: String, val passed: String, val notPassed: String,
    val breakTime: String, val breakBody: String, val resume: String,
    val skipPhase: String, val chimeOn: String, val chimeOff: String,
    val focusRoundOf: String, val blockLengths: String,
    val focusMinutes: String, val shortBreakMinutes: String,
    val longBreakMinutes: String, val roundsToLongBreak: String,
    val decreaseLabel: String, val increaseLabel: String,
    val finishEarly: String, val results: String, val reviewAnswers: String,
    val bookmark: String, val suspend: String, val unsuspend: String,
    val due: String, val weak: String, val mastered: String,
    val suspendedLabel: String, val lapses: String, val cards: String,
    val cardsOne: String,
    val selectAllThatApply: String, val tapInOrder: String,
    val matchPairs: String, val fillBlanks: String,
    val achievementTitles: Map<String, String>,
    val level: String, val xp: String, val streak: String,
    val achievementsBody: String, val statsBody: String,
    val hubPractice: String, val hubFixWeak: String,
    val hubBrowse: String, val hubProgress: String,
    val trueLabel: String, val falseLabel: String,
    val undo: String, val showHint: String, val hintLabel: String,
    val clearSearch: String, val clearFilters: String,
    val filterAll: String, val filterUnlocked: String,
    val filterLocked: String, val locked: String,
    val noAchievementsMatch: String, val noAchievementsMatchBody: String,
    val showAll: String,
    val typeLabels: Map<String, String>,
    val difficultyLabels: Map<String, String>,
    val flagLabels: Map<String, String>,
    val sortLabels: Map<String, String>,
    val pathStateLabels: Map<String, String>,
    val stageLabels: Map<String, String>,
    /** True only for [FIL]; picks the registry label language below. */
    val filipino: Boolean = false,
) {
    fun achievementTitle(id: String): String = achievementTitles[id] ?: id
    /** Count of one never reads "1 cards" / "1 lives left". */
    fun cardsCount(count: Int): String =
        (if (count == 1) cardsOne else cards).format(count)
    fun livesLeftCount(count: Int): String =
        (if (count == 1) livesLeftOne else livesLeft).format(count)
    /**
     * Native nine come from [typeLabels] verbatim (EN is sentence-case
     * here, unlike the registry's Title Case exam labels); the twenty
     * exam-grade types delegate to [QuestionTypeRegistry] instead of
     * leaking the raw wire name. Unknown wires still echo themselves.
     */
    fun typeLabel(wireName: String): String = typeLabels[wireName]
        ?: QuestionTypeRegistry.fromWireName(wireName)?.label(filipino)
        ?: wireName
    fun difficultyLabel(wireName: String): String =
        difficultyLabels[wireName] ?: wireName
    fun flagLabel(name: String): String = flagLabels[name] ?: name
    fun sortLabel(name: String): String = sortLabels[name] ?: name
    fun pathStateLabel(name: String): String = pathStateLabels[name] ?: name
    fun stageLabel(wireName: String): String = stageLabels[wireName] ?: wireName

    /**
     * Human-readable correct answer for sitting feedback/review,
     * from structured fields (never the flat wire string): a
     * true/false card reads [trueLabel]/[falseLabel], never the
     * lowercase wire values `true`/`false` (QA SS-D3), and
     * structured types join their parts instead of leaking the
     * canonical JSON/separator form (QA SS-D5).
     */
    fun displayAnswer(question: Question): String = when (question.type) {
        QuestionType.TRUE_FALSE -> when (question.answer.trim().lowercase()) {
            "true" -> trueLabel
            "false" -> falseLabel
            else -> question.answer
        }
        QuestionType.MULTIPLE_SELECT ->
            question.correctOptions.joinToString(", ")
                .ifBlank { question.canonicalAnswer() }
        QuestionType.ORDERING ->
            question.items.joinToString(" \u2192 ")
                .ifBlank { question.canonicalAnswer() }
        QuestionType.MATCHING ->
            question.pairs.joinToString("; ") { "${it.left} \u2192 ${it.right}" }
                .ifBlank { question.canonicalAnswer() }
        QuestionType.WORD_BANK ->
            question.blanks.joinToString(", ")
                .ifBlank { question.canonicalAnswer() }
        else -> question.answer
    }

    companion object {
        /**
         * EN sentence-case native labels, keyed by native type.
         * The keys/order of [EN.typeLabels] derive from the
         * registry capability flags (unification step 3, study
         * surface); only these label strings are local, because
         * they differ from the registry's Title Case exam labels.
         */
        private val EN_NATIVE_TYPE_LABELS: Map<QuestionType, String> =
            mapOf(
                QuestionType.MULTIPLE_CHOICE to "Multiple choice",
                QuestionType.MULTIPLE_SELECT to "Multiple select",
                QuestionType.TRUE_FALSE to "True or false",
                QuestionType.FILL_BLANK to "Fill in the blank",
                QuestionType.SHORT_ANSWER to "Short answer",
                QuestionType.FLASHCARD to "Flashcard",
                QuestionType.MATCHING to "Matching",
                QuestionType.ORDERING to "Ordering",
                QuestionType.WORD_BANK to "Word bank",
            )

        fun forTag(tag: String?): StudyStrings =
            if (tag?.lowercase()?.startsWith("fil") == true ||
                tag?.lowercase()?.startsWith("tl") == true) FIL else EN

        val EN = StudyStrings(
            hubTitle = "Study systems", hubEyebrow = "Exam · Cram · Arena · Focus",
            exam = "Exam sitting", examBody = "A timed paper. Flag, revisit, submit once.",
            cram = "Cram", cramBody = "Schedule-free blitz. Misses come back until they stick.",
            arena = "Arena", arenaBody = "30 seconds a question, 3 lives, combo score.",
            focus = "Focus", focusBody = "Pomodoro blocks over your due queue.",
            leeches = "Leeches", leechesBody = "Cards that keep lapsing, worst first.",
            weakSpots = "Weak spots", weakSpotsBody = "Concepts dragging your accuracy down.",
            tagExplorer = "Tag explorer", tagExplorerBody = "Every tag, with due and weak counts.",
            questionBank = "Question bank", questionBankBody = "Search every question you own.",
            cardBrowser = "Card browser", cardBrowserBody = "Filter by stage, flag and difficulty.",
            repairQueue = "Repair queue", repairQueueBody = "One queue that fixes what is shaky.",
            learningPath = "Learning path", learningPathBody = "Stages from weakest concept up.",
            achievements = "Achievements", stats = "Stats",
            start = "Start", next = "Next", previous = "Previous",
            submitExam = "Submit exam", flag = "Flag", flagged = "Flagged",
            unanswered = "Unanswered", correct = "Correct", incorrect = "Not quite",
            skipped = "Skipped", check = "Check", reveal = "Reveal answer",
            gotIt = "Got it", missedIt = "Missed it", typeAnswer = "Type your answer",
            searchCards = "Search cards", noCards = "Nothing here yet",
            noCardsBody = "No cards match. Study a deck and this fills itself in.",
            emptyLibrary = "No decks yet",
            emptyLibraryBody = "Import or create a deck first — every mode here runs on your real cards.",
            questionOf = "Question %1\$d of %2\$d", timeLeft = "Time left %1\$s",
            livesLeft = "%1\$d lives left", livesLeftOne = "%1\$d life left",
            combo = "Combo ×%1\$d",
            score = "Score", xpEarned = "XP earned", accuracy = "Accuracy",
            passed = "Passed", notPassed = "Not passed yet",
            breakTime = "Break", breakBody = "Rest your eyes. The queue waits.",
            resume = "Resume", finishEarly = "Finish early", results = "Results",
            skipPhase = "Skip phase", chimeOn = "Chime on", chimeOff = "Chime off",
            focusRoundOf = "Round %1\$d of %2\$d", blockLengths = "Block lengths",
            focusMinutes = "Focus", shortBreakMinutes = "Short break",
            longBreakMinutes = "Long break",
            roundsToLongBreak = "Rounds to long break",
            decreaseLabel = "Decrease %1\$s", increaseLabel = "Increase %1\$s",
            reviewAnswers = "Review answers", bookmark = "Bookmark",
            suspend = "Pause card", unsuspend = "Un-pause card",
            due = "Due", weak = "Weak", mastered = "Mastered",
            suspendedLabel = "Paused", lapses = "missed %1\$d×", cards = "%1\$d cards",
            cardsOne = "%1\$d card",
            selectAllThatApply = "Select all that apply", tapInOrder = "Tap in order",
            matchPairs = "Match each pair", fillBlanks = "Fill the blanks in order",
            achievementTitles = mapOf(
                "first-deck" to "First deck", "hundred" to "100 answered",
                "thousand" to "1,000 answered", "perfect" to "Perfect quiz",
                "streak-7" to "7-day streak", "streak-30" to "30-day streak",
                "night-owl" to "Night owl", "early-bird" to "Early bird",
                "deck-master" to "Deck master", "quiz-master" to "Quiz master",
                "recall-expert" to "Recall expert", "combo-10" to "Combo ×10",
            ),
            level = "Level", xp = "XP", streak = "Streak",
            achievementsBody = "Badges you have earned by studying.",
            hubPractice = "Practice", hubFixWeak = "Fix what's weak",
            hubBrowse = "Browse your cards", hubProgress = "Your progress",
            statsBody = "Accuracy, XP and your due forecast.",
            trueLabel = "True", falseLabel = "False",
            undo = "Undo", showHint = "Show hint", hintLabel = "Hint: %1\$s",
            clearSearch = "Clear search", clearFilters = "Clear filters",
            filterAll = "All", filterUnlocked = "Unlocked",
            filterLocked = "Locked", locked = "Locked",
            noAchievementsMatch = "No achievements here",
            noAchievementsMatchBody = "Nothing matches this filter yet. Keep studying, or show everything.",
            showAll = "Show all",
            // Native-route types on DECK_STUDY, in QuestionType
            // order as always; a native type without a local
            // override falls back to its registry label instead
            // of vanishing from the map.
            typeLabels = QuestionTypeRegistry
                .typesFor(QuestionSurface.DECK_STUDY)
                .filter { it.deckWireRoute == DeckWireRoute.NATIVE }
                .sortedBy { it.native!!.ordinal }
                .associate { info ->
                    info.wireName to
                        (EN_NATIVE_TYPE_LABELS[info.native]
                            ?: info.labelEn)
                },
            difficultyLabels = mapOf(
                "easy" to "Easy", "medium" to "Medium", "hard" to "Hard",
            ),
            flagLabels = mapOf(
                "ANY" to "All", "BOOKMARKED" to "Bookmarked",
                "SUSPENDED" to "Paused", "MASTERED" to "Mastered",
                "DUE" to "Due", "NEW" to "New", "WEAK" to "Weak",
                "LEECH" to "Leech",
            ),
            sortLabels = mapOf(
                "AUTHORED" to "Authored order", "WEAKEST" to "Weakest first",
                "MOST_LAPSED" to "Most lapsed", "DUE_SOONEST" to "Due soonest",
                "HARDEST" to "Hardest first", "NEWEST_SEEN" to "Recently seen",
            ),
            pathStateLabels = mapOf(
                "DONE" to "Done", "AVAILABLE" to "Available",
                "LOCKED" to "Locked",
            ),
            stageLabels = mapOf(
                "new" to "New", "learning" to "Learning",
                "young" to "Young", "mature" to "Mature",
            ),
        )

        val FIL = StudyStrings(
            filipino = true,
            hubTitle = "Sistema ng pag-aaral", hubEyebrow = "Exam · Cram · Arena · Focus",
            exam = "Pagsusulit", examBody = "May oras na papel. I-flag, balikan, isang submit lang.",
            cram = "Cram", cramBody = "Mabilisang review. Bumabalik ang mali hanggang tumama.",
            arena = "Arena", arenaBody = "30 segundo bawat tanong, 3 buhay, combo score.",
            focus = "Focus", focusBody = "Pomodoro blocks sa due queue mo.",
            leeches = "Leeches", leechesBody = "Mga card na laging nalilimutan, pinakamalala muna.",
            weakSpots = "Mahihinang bahagi", weakSpotsBody = "Mga konseptong humihila pababa sa accuracy mo.",
            tagExplorer = "Tag explorer", tagExplorerBody = "Lahat ng tag, may due at weak counts.",
            questionBank = "Question bank", questionBankBody = "Hanapin ang lahat ng tanong mo.",
            cardBrowser = "Card browser", cardBrowserBody = "I-filter ayon sa stage, flag at hirap.",
            repairQueue = "Repair queue", repairQueueBody = "Isang queue na nag-aayos ng mahihina.",
            learningPath = "Learning path", learningPathBody = "Mga stage mula sa pinakamahinang konsepto.",
            achievements = "Mga tagumpay", stats = "Estadistika",
            start = "Simulan", next = "Susunod", previous = "Nakaraan",
            submitExam = "I-submit ang exam", flag = "I-flag", flagged = "Naka-flag",
            unanswered = "Walang sagot", correct = "Tama", incorrect = "Hindi pa tama",
            skipped = "Nilaktawan", check = "Suriin", reveal = "Ipakita ang sagot",
            gotIt = "Alam ko", missedIt = "Hindi ko alam", typeAnswer = "I-type ang sagot mo",
            searchCards = "Maghanap ng card", noCards = "Wala pa rito",
            noCardsBody = "Walang tumutugmang card. Mag-aral ng deck at mapupuno ito.",
            emptyLibrary = "Wala pang deck",
            emptyLibraryBody = "Mag-import o gumawa muna ng deck — lahat ng mode dito ay sa totoong card mo tumatakbo.",
            questionOf = "Tanong %1\$d sa %2\$d", timeLeft = "Natitirang oras %1\$s",
            livesLeft = "%1\$d buhay pa", livesLeftOne = "%1\$d buhay pa",
            combo = "Combo ×%1\$d",
            score = "Score", xpEarned = "XP na nakuha", accuracy = "Accuracy",
            passed = "Pasado", notPassed = "Hindi pa pasado",
            breakTime = "Pahinga", breakBody = "Ipahinga ang mata. Naghihintay ang queue.",
            resume = "Magpatuloy", finishEarly = "Tapusin nang maaga", results = "Resulta",
            skipPhase = "Laktawan ang yugto", chimeOn = "Chime: naka-on",
            chimeOff = "Chime: naka-off",
            focusRoundOf = "Round %1\$d ng %2\$d",
            blockLengths = "Haba ng mga block",
            focusMinutes = "Focus", shortBreakMinutes = "Maikling pahinga",
            longBreakMinutes = "Mahabang pahinga",
            roundsToLongBreak = "Rounds bago ang mahabang pahinga",
            decreaseLabel = "Bawasan ang %1\$s",
            increaseLabel = "Dagdagan ang %1\$s",
            reviewAnswers = "Balikan ang mga sagot", bookmark = "Bookmark",
            suspend = "I-pause ang card", unsuspend = "I-unpause ang card",
            due = "Due", weak = "Mahina", mastered = "Mastered na",
            suspendedLabel = "Naka-pause", lapses = "namali %1\$d×", cards = "%1\$d card",
            cardsOne = "%1\$d card",
            selectAllThatApply = "Piliin ang lahat ng tama", tapInOrder = "I-tap nang sunod-sunod",
            matchPairs = "Itugma ang bawat pares", fillBlanks = "Punan ang mga patlang nang sunod-sunod",
            achievementTitles = mapOf(
                "first-deck" to "Unang deck", "hundred" to "100 nasagutan",
                "thousand" to "1,000 nasagutan", "perfect" to "Perpektong quiz",
                "streak-7" to "7 araw na streak", "streak-30" to "30 araw na streak",
                "night-owl" to "Night owl", "early-bird" to "Early bird",
                "deck-master" to "Deck master", "quiz-master" to "Quiz master",
                "recall-expert" to "Recall expert", "combo-10" to "Combo ×10",
            ),
            level = "Antas", xp = "XP", streak = "Streak",
            achievementsBody = "Mga badge na nakuha mo sa pag-aaral.",
            hubPractice = "Pagsasanay", hubFixWeak = "Ayusin ang mahihina",
            hubBrowse = "Tingnan ang mga card mo", hubProgress = "Ang progreso mo",
            statsBody = "Accuracy, XP at forecast ng due mo.",
            trueLabel = "Totoo", falseLabel = "Mali",
            undo = "I-undo", showHint = "Ipakita ang pahiwatig",
            hintLabel = "Pahiwatig: %1\$s",
            clearSearch = "I-clear ang paghahanap",
            clearFilters = "I-clear ang mga filter",
            filterAll = "Lahat", filterUnlocked = "Na-unlock",
            filterLocked = "Naka-lock", locked = "Naka-lock",
            noAchievementsMatch = "Walang achievement dito",
            noAchievementsMatchBody = "Walang tumutugma sa filter na ito. Mag-aral pa, o ipakita ang lahat.",
            showAll = "Ipakita ang lahat",
            // Identical to the registry's FIL native labels; derive
            // from the same DECK_STUDY native-route flags as EN
            // (registry order, as before) rather than duplicate.
            typeLabels = QuestionTypeRegistry
                .typesFor(QuestionSurface.DECK_STUDY)
                .filter { it.deckWireRoute == DeckWireRoute.NATIVE }
                .associate { it.wireName to it.labelFil },
            difficultyLabels = mapOf(
                "easy" to "Madali", "medium" to "Katamtaman",
                "hard" to "Mahirap",
            ),
            flagLabels = mapOf(
                "ANY" to "Lahat", "BOOKMARKED" to "Naka-bookmark",
                "SUSPENDED" to "Naka-pause", "MASTERED" to "Mastered na",
                "DUE" to "Due", "NEW" to "Bago", "WEAK" to "Mahina",
                "LEECH" to "Leech",
            ),
            sortLabels = mapOf(
                "AUTHORED" to "Ayon sa pagkakasulat",
                "WEAKEST" to "Pinakamahina muna",
                "MOST_LAPSED" to "Pinakamaraming nalimutan",
                "DUE_SOONEST" to "Pinakamalapit na due",
                "HARDEST" to "Pinakamahirap muna",
                "NEWEST_SEEN" to "Kamakailang nakita",
            ),
            pathStateLabels = mapOf(
                "DONE" to "Tapos na", "AVAILABLE" to "Puwede na",
                "LOCKED" to "Naka-lock",
            ),
            stageLabels = mapOf(
                "new" to "Bago", "learning" to "Natututunan",
                "young" to "Bata pa", "mature" to "Mature na",
            ),
        )
    }
}
