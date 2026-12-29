package net.markdrew.biblebowl.web

import net.markdrew.biblebowl.api.StudySection
import net.markdrew.biblebowl.generation.quiz.QuizKind
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.web.screens.label

/**
 * Hash-route strings, kept identical to the Compose app's Routes so existing links from the
 * Hugo site (`/app/#study`, `/app/#downloads`, …) keep working unchanged.
 */
object Routes {
    const val STUDY = "study"
    const val STUDY_INDICES = "study/indices"
    const val STUDY_HEADINGS = "study/headings"
    const val QUIZ = "quiz"
    const val QUESTIONS = "questions"
    const val QUESTIONS_NEW = "questions/new"
    const val QUESTIONS_MODERATE = "questions/moderate"
    const val DOWNLOADS = "downloads"
    const val REGISTER = "event/register"
    const val GRADING = "event/grading"
    const val STANDINGS = "event/standings"
    const val MY_SCORES = "event/my-scores"
    const val SIGN_IN = "signin"
    const val ACCOUNT = "account"
    const val PRACTICE = "practice"
    const val PRACTICE_PEOPLE = "practice/people"
    const val PRACTICE_REVIEW = "practice/review"
    const val PRACTICE_PROGRESS = "practice/progress"
    const val PRACTICE_FIND_THE_VERSE = "practice/find-the-verse"
    const val PRACTICE_CHAPTER = "practice/chapter" // + "/ACT9"
    const val PLAY = "play" // + "?code=12345", from the big screen's QR code
    const val HOST = "host"
    const val HOST_GAME = "host/game"
    const val ADMIN_SEASON = "admin/season"
    const val ADMIN_MATERIALS = "admin/materials"
    const val ADMIN_REGISTRATIONS = "admin/registrations"
    const val ADMIN_COUNTS = "admin/counts"
    const val ADMIN_HOUSING = "admin/housing"
    const val ADMIN_TRIBES = "admin/tribes"
    const val ADMIN_TESTERS = "admin/testers"
    const val ADMIN_USERS = "admin/users"
    const val ADMIN_MERGE_PEOPLE = "admin/people"
}

/**
 * The Study & Practice section pages live under `#study/<slug>` — one per shared-api
 * [StudySection]. The navbar's Study & Practice dropdown (nav.html) and the Site Map
 * (sitemap.html) render the same list from the generated site/data/study-sections.json, which
 * regenerates automatically when the enum changes (:shared-api JVM builds and deploy-web.sh;
 * a jvmTest fails CI while the committed copy is stale). `#study` itself is the overview page
 * whose cards link to these.
 */
val StudySection.route: String get() = "${Routes.STUDY}/$slug"

/** The section whose page is [route] (`study/<slug>`), or null for any other route. */
fun StudySection.Companion.fromRoute(route: String): StudySection? =
    StudySection.entries.firstOrNull { it.route == route }

/**
 * Each quiz is its own page at `#quiz/<section slug>`, reached from its study section's page and
 * crumbed back to it (Home › Study & Practice › Verses › Quiz). There is no quiz-of-quizzes page:
 * a bare `#quiz` — and the old single screen's `#quiz?source=…` — redirect (see Shell).
 */
val QuizKind.route: String get() = "${Routes.QUIZ}/$slug"

/** The quiz whose page is [route] (`quiz/<slug>`), or null for any other route. */
fun QuizKind.Companion.fromRoute(route: String): QuizKind? =
    route.removePrefix("${Routes.QUIZ}/").takeIf { it != route }?.let { QuizKind.bySlug(it) }

/** Extra practice on [chapter] (`practice/chapter/ACT9`). */
/** [personId]'s progress, for the adult whose account they are on. */
fun practiceProgressRoute(personId: String): String = "${Routes.PRACTICE_PROGRESS}?person=$personId"

fun practiceChapterRoute(chapter: ChapterRef): String = "${Routes.PRACTICE_CHAPTER}/${chapter.serialize()}"

/** The season's chapter that [route] practices, or null for any other route. */
fun practiceChapterOf(route: String): ChapterRef? =
    Session.studySet.chapterRefs.firstOrNull { practiceChapterRoute(it) == route }

fun isPracticeRoute(route: String): Boolean = route == Routes.PRACTICE || route.startsWith("${Routes.PRACTICE}/")

/** Live games are part of Study & Practice too. */
fun isGameRoute(route: String): Boolean = route == Routes.PLAY || route == Routes.HOST || route == Routes.HOST_GAME

/**
 * Study-family destinations reached from the hub (`#study`, the app's Study & Practice page);
 * they anchor breadcrumb grouping (Home › Study & Practice › X). The navbar has a single
 * Study & Practice entry — these are not nav items.
 */
enum class TopDestination(val route: String, val label: String) {
    QUESTIONS(Routes.QUESTIONS, "Community Questions"),
}

/** The top-level parent of [route] (e.g. `questions/new` → QUESTIONS), or null for signin/account/admin. */
fun topDestinationOf(route: String): TopDestination? =
    TopDestination.entries.firstOrNull { route == it.route || route.startsWith("${it.route}/") }

/** Human label for [route], used for breadcrumbs and the document title. */
fun routeLabel(route: String): String =
    StudySection.fromRoute(route)?.title ?: QuizKind.fromRoute(route)?.let { "${it.title} Quiz" } ?: when (route) {
    Routes.STUDY -> "Study & Practice" // the overview: one card per study-focus section
    Routes.STUDY_INDICES -> "Names & Numbers"
    Routes.STUDY_HEADINGS -> "Headings Browser" // distinct from the Chapter Headings section page
    Routes.QUESTIONS -> "Community Questions"
    Routes.QUESTIONS_NEW -> "Submit a Question"
    Routes.QUESTIONS_MODERATE -> "Moderate Questions"
    Routes.DOWNLOADS -> "Downloads"
    Routes.REGISTER -> "Registration"
    Routes.GRADING -> "Grading Desk"
    Routes.STANDINGS -> "Standings"
    Routes.MY_SCORES -> "My Scores"
    Routes.SIGN_IN -> "Sign In"
    Routes.ACCOUNT -> "Account"
    Routes.PRACTICE -> "Practice"
    Routes.PRACTICE_PEOPLE -> "Who's Practicing"
    Routes.PRACTICE_REVIEW -> "Daily Review"
    Routes.PRACTICE_PROGRESS -> "Progress"
    Routes.PRACTICE_FIND_THE_VERSE -> "Find the Verse"
    Routes.PLAY -> "Join a Game"
    Routes.HOST -> "Host a Game"
    Routes.HOST_GAME -> "Live Game"
    Routes.ADMIN_SEASON -> "Season Settings"
    Routes.ADMIN_MATERIALS -> "Study Materials"
    Routes.ADMIN_REGISTRATIONS -> "Registrations"
    Routes.ADMIN_COUNTS -> "Registration Counts"
    Routes.ADMIN_HOUSING -> "Housing"
    Routes.ADMIN_TRIBES -> "Tribes"
    Routes.ADMIN_TESTERS -> "Tester IDs"
    Routes.ADMIN_USERS -> "Users"
    Routes.ADMIN_MERGE_PEOPLE -> "Merge People"
    else -> practiceChapterOf(route)?.label() ?: "Study & Practice"
}
