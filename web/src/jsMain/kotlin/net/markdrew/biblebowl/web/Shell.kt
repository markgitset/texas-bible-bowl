package net.markdrew.biblebowl.web

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.Permission
import net.markdrew.biblebowl.api.StudySection
import net.markdrew.biblebowl.api.hasEventWidePermission
import net.markdrew.biblebowl.generation.quiz.QuizKind
import net.markdrew.biblebowl.web.screens.AccountScreen
import net.markdrew.biblebowl.web.ui.wakingSpinner
import net.markdrew.biblebowl.web.screens.AdminCountsScreen
import net.markdrew.biblebowl.web.screens.AdminHousingScreen
import net.markdrew.biblebowl.web.screens.AdminTribesScreen
import net.markdrew.biblebowl.web.screens.AdminRegistrationsScreen
import net.markdrew.biblebowl.web.screens.AdminSeasonScreen
import net.markdrew.biblebowl.web.screens.AdminTestersScreen
import net.markdrew.biblebowl.web.screens.AdminMaterialsScreen
import net.markdrew.biblebowl.web.screens.AdminMergePeopleScreen
import net.markdrew.biblebowl.web.screens.AdminUsersScreen
import net.markdrew.biblebowl.web.screens.AuthScreen
import net.markdrew.biblebowl.web.screens.ContributeScreen
import net.markdrew.biblebowl.web.screens.DownloadsScreen
import net.markdrew.biblebowl.web.screens.FindTheVerseScreen
import net.markdrew.biblebowl.web.screens.GradingScreen
import net.markdrew.biblebowl.web.screens.ModerateScreen
import net.markdrew.biblebowl.web.screens.HeadingsScreen
import net.markdrew.biblebowl.web.screens.HostGameScreen
import net.markdrew.biblebowl.web.screens.HostScreen
import net.markdrew.biblebowl.web.screens.IndexScreen
import net.markdrew.biblebowl.web.screens.MyScoresScreen
import net.markdrew.biblebowl.web.screens.PlayScreen
import net.markdrew.biblebowl.web.screens.PracticePeopleScreen
import net.markdrew.biblebowl.web.screens.PracticeScreen
import net.markdrew.biblebowl.web.screens.ProgressScreen
import net.markdrew.biblebowl.web.screens.QuestionsScreen
import net.markdrew.biblebowl.web.screens.QuizScreen
import net.markdrew.biblebowl.web.screens.RegisterScreen
import net.markdrew.biblebowl.web.screens.ReviewScreen
import net.markdrew.biblebowl.web.screens.StandingsScreen
import org.w3c.dom.HTMLElement
import org.w3c.dom.asList

private external fun encodeURIComponent(value: String): String
private external fun decodeURIComponent(value: String): String

/**
 * Owns the render loop: listens for hash changes and session changes, keeps the static navbar's
 * active state in sync, and renders the current route's screen into `#app`.
 *
 * Hashes may carry a query suffix (`#questions?book=ACT&chapter=22`) so scoped study views are
 * shareable/bookmarkable; the route (path before `?`) alone drives screen selection, nav state,
 * and the unsaved-changes guard, so filter changes never count as navigation.
 */
object Shell {
    val scope = MainScope()
    private lateinit var app: HTMLElement

    /**
     * Screen-registered dirty check (e.g. the season editor's unsaved draft). While it reports
     * true, leaving the route — by hash navigation or by unloading the page for a static-site
     * link — first asks the user. Cleared on every route change, so a screen must re-register
     * it each render.
     */
    var unsavedChanges: (() -> Boolean)? = null
    /** Work that belongs to the page being shown, such as a live game's connection. */
    private var pageJob: Job? = null

    /** Runs [block] until the page is drawn again or left. */
    fun launchForPage(block: suspend CoroutineScope.() -> Unit) {
        val page = pageJob ?: Job(scope.coroutineContext[Job]).also { pageJob = it }
        scope.launch(page, block = block)
    }

    /** Gives a live game the whole window, without the site's menus, until the page is drawn again or left. */
    fun hideSiteMenus() {
        document.body?.classList?.add("tbb-game-open")
    }

    fun showSiteMenus() {
        document.body?.classList?.remove("tbb-game-open")
    }

    private var routeShown: String? = null
    private var restoringHash = false

    fun start() {
        app = document.getElementById("app") as HTMLElement
        populateStudySections()
        Session.onChange = { render() }
        // Practice waits for this rather than flashing "Not open yet" or a sign-in form first.
        Session.boot(scope, onBooted = { if (isPracticeRoute(currentRoute()) || isGameRoute(currentRoute())) render() })
        window.addEventListener("hashchange", { render() })
        // Static-site links leave by unloading the page, not by hashchange — same guard applies
        // (the browser shows its own generic leave prompt).
        window.addEventListener("beforeunload", { event ->
            if (unsavedChanges?.invoke() == true) {
                event.preventDefault()
                event.asDynamic().returnValue = ""
            }
        })
        render()
    }

    /**
     * Dev-shell support: the checked-in dev index.html marks its Study & Practice dropdown with
     * `data-study-sections` instead of hand-listing the sections; fill it from [StudySection]
     * here so it can't drift from the enum. Production markup has no marker (Hugo's nav.html
     * renders the items statically from the generated site/data/study-sections.json), making
     * this a no-op there. Runs before the first render so updateNav sees the items.
     */
    private fun populateStudySections() {
        document.querySelectorAll("[data-study-sections]").asList().forEach { node ->
            val list = node as? HTMLElement ?: return@forEach
            StudySection.entries.forEach { section ->
                list.child("li") {
                    child("a", "dropdown-item", section.title) {
                        setAttribute("data-route", section.route)
                        setAttribute("href", "#${section.route}")
                    }
                }
            }
        }
    }

    private fun currentHash(): String = window.location.hash.substringAfter('#', "")

    /**
     * The route encoded in the URL hash (its path part, before any `?` query); a blank hash falls
     * back to [Routes.STUDY] — the hub — where unknown routes also land.
     */
    private fun currentRoute(): String =
        currentHash().substringBefore('?').ifBlank { Routes.STUDY }

    /** The current hash's query parameters (`#questions?book=ACT&chapter=22` → {book=ACT, chapter=22}). */
    fun currentParams(): Map<String, String> =
        currentHash().substringAfter('?', "")
            .split('&')
            .filter { it.isNotBlank() }
            .associate { it.substringBefore('=') to decodeURIComponent(it.substringAfter('=', "")) }

    fun navigate(route: String) {
        window.location.hash = route // triggers hashchange → render
    }

    /**
     * Rewrites the current hash's query in place — no navigation, no render, no history entry — so
     * a screen's filter chips keep the address bar shareable without spamming Back.
     */
    fun replaceParams(params: List<Pair<String, String>>) {
        val query = params.joinToString("&") { (k, v) -> "$k=${encodeURIComponent(v)}" }
        val hash = "#" + currentRoute() + (if (query.isEmpty()) "" else "?$query")
        window.history.replaceState(null, "", hash)
    }

    private fun render() {
        val route = currentRoute()
        if (restoringHash) {
            // The hashchange we triggered ourselves while vetoing a navigation — swallow it.
            restoringHash = false
            return
        }
        val previous = routeShown
        if (previous != null && previous != route && unsavedChanges?.invoke() == true &&
            !window.confirm("You have unsaved changes on this page. Leave without saving?")
        ) {
            restoringHash = true
            window.location.hash = previous
            return
        }
        // Cleared on every render (not just route changes): whatever screen renders below
        // re-registers its own check, so a replaced screen can't leave a stale one behind.
        unsavedChanges = null
        pageJob?.cancel()
        pageJob = null
        document.body?.classList?.remove("tbb-game-open")
        document.querySelectorAll("dialog.tbb-dialog").asList().forEach { (it as HTMLElement).remove() }
        routeShown = route
        updateNav(route)
        document.title = "${routeLabel(route)} | Texas Bible Bowl"
        app.clear()
        breadcrumbs(route)
        // content-body opts into the site's content styles (navy headings/tables, gold link hovers).
        val screen = app.child("div", "content-body")
        renderScreen(route, screen)
        window.scrollTo(0.0, 0.0)
    }

    /**
     * Site-style breadcrumb trail — the app shares the site's navbar, so in-app wayfinding
     * rides on breadcrumbs instead of a tab row. Study-family routes trace back through the
     * hub (Home › Study & Practice › …), which is the app's own `#study` page; account/event/
     * admin routes are entered from the user menu, so they get just Home › {label}.
     */
    private fun breadcrumbs(route: String) {
        app.child("nav") {
            setAttribute("aria-label", "breadcrumb")
            child("ol", "breadcrumb small mb-3") {
                child("li", "breadcrumb-item") {
                    child("a", text = "Home") { setAttribute("href", "../") }
                }
                val top = topDestinationOf(route)
                val quiz = QuizKind.fromRoute(route)
                if (route != Routes.STUDY && (top != null || quiz != null || route.startsWith("study/") || isPracticeRoute(route) || isGameRoute(route))) {
                    child("li", "breadcrumb-item") {
                        child("a", text = "Study & Practice") { setAttribute("href", "#${Routes.STUDY}") }
                    }
                }
                if (top != null && top.route != route) {
                    child("li", "breadcrumb-item") {
                        child("a", text = top.label) { setAttribute("href", "#${top.route}") }
                    }
                }
                if (isPracticeRoute(route) && route != Routes.PRACTICE) {
                    child("li", "breadcrumb-item") {
                        child("a", text = "Practice") { setAttribute("href", "#${Routes.PRACTICE}") }
                    }
                }
                // A quiz belongs to its study section: Home › Study & Practice › Verses › Quiz.
                if (quiz != null) {
                    child("li", "breadcrumb-item") {
                        child("a", text = quiz.section.title) { setAttribute("href", "#${quiz.section.route}") }
                    }
                }
                child("li", "breadcrumb-item active", if (quiz != null) "Quiz" else routeLabel(route)) {
                    setAttribute("aria-current", "page")
                }
            }
        }
    }

    private fun updateNav(route: String) {
        // The merged navbar's app links carry data-route: the Study & Practice dropdown toggle
        // (data-route "study") lights for the whole study family — the overview, the section pages,
        // and the hub-reached tools (quiz, questions) — since it is the one nav path to all of them.
        // Dropdown ITEMS (the overview + one item per section) match their route exactly, so only
        // the current page's menu entry is marked.
        document.querySelectorAll("[data-route]").asList().forEach { node ->
            val el = node as? HTMLElement ?: return@forEach
            val dest = el.getAttribute("data-route") ?: return@forEach
            val active = if (el.classList.contains("dropdown-item")) {
                route == dest
            } else {
                val studyFamily =
                    dest == Routes.STUDY && (
                        topDestinationOf(route) != null || QuizKind.fromRoute(route) != null || route == Routes.DOWNLOADS ||
                            isPracticeRoute(route) || isGameRoute(route)
                    )
                route == dest || route.startsWith("$dest/") || studyFamily
            }
            el.classList.toggle("active", active)
        }
        // Collapse the mobile menu after navigating — a hash change doesn't reload the page,
        // so Bootstrap would otherwise leave it open over the new screen.
        document.getElementById("mainNav")?.classList?.remove("show")

        val slot = document.getElementById("accountSlot") as HTMLElement
        slot.clear()
        val user = Session.user
        slot.classList.toggle("dropdown", user != null)
        val handedTo = PracticeDevice.person?.takeIf { PracticeDevice.isChildDevice }
        if (handedTo != null) {
            slot.child("a", "btn btn-outline-light btn-sm px-3") {
                setAttribute("href", "#${Routes.PRACTICE}")
                child("i", "bi bi-person-circle me-1")
                append(handedTo.firstName)
            }
        } else if (user == null) {
            slot.child("a", "btn btn-outline-light btn-sm px-3", "Sign in") {
                setAttribute("href", "#${Routes.SIGN_IN}")
            }
        } else {
            // The one menu renderer (NavMenu.kt) — Session caches its HTML for static pages.
            renderAccountMenu(slot, buildNavMenu(user, Session.season)) { Session.signOut() }
        }
    }

    private fun renderScreen(route: String, container: HTMLElement) {
        when (route) {
            Routes.STUDY -> DownloadsScreen.render(container) // the Study & Practice overview
            Routes.STUDY_INDICES -> IndexScreen.render(container)
            Routes.STUDY_HEADINGS -> HeadingsScreen.render(container)
            // No quiz-of-quizzes page: each quiz lives under its section. The old single screen's
            // `#quiz?source=headings&…` lands on that quiz with its scope kept; a bare #quiz → the hub.
            Routes.QUIZ -> {
                val params = currentParams()
                val legacy = QuizKind.byLegacySource(params["source"])
                val query = params.filterKeys { it != "source" }.entries
                    .joinToString("&") { (k, v) -> "$k=${encodeURIComponent(v)}" }
                window.location.replace(
                    if (legacy == null) "#${Routes.STUDY}" else "#${legacy.route}" + (if (query.isEmpty()) "" else "?$query"),
                )
            }
            Routes.QUESTIONS -> QuestionsScreen.render(container, currentParams())
            // Legacy alias: the download center grew into the hub. replace() keeps Back working.
            Routes.DOWNLOADS -> window.location.replace("#${Routes.STUDY}")
            Routes.SIGN_IN -> AuthScreen.render(container)
            Routes.ACCOUNT -> AccountScreen.render(container)
            // Sign-in only, no permission: step 1 is where a signed-in user *becomes* a coach
            // (self-serve congregation creation); a TEAM_MANAGE gate would lock them out of it.
            // The server scope-checks every mutation regardless.
            Routes.REGISTER -> feature(container, Session.registrationVisible) {
                signedIn(container) { RegisterScreen.render(container) }
            }
            // Sign-in only: the server scopes the response (owned entries + coached congregations).
            Routes.MY_SCORES -> feature(container, Session.gradingVisible) {
                signedIn(container) { MyScoresScreen.render(container) }
            }
            Routes.GRADING -> feature(container, Session.gradingVisible) {
                gatedEventWide(container, Permission.SCORE_ENTER) { GradingScreen.render(container) }
            }
            Routes.STANDINGS -> feature(container, Session.gradingVisible) {
                gatedEventWide(container, Permission.SCORE_VIEW_ALL) { StandingsScreen.render(container) }
            }
            Routes.PRACTICE -> practice(container) { PracticeScreen.render(container) }
            Routes.PRACTICE_PEOPLE -> practice(container) { PracticePeopleScreen.render(container) }
            Routes.PRACTICE_REVIEW -> practice(container) { ReviewScreen.render(container, chapter = null) }
            Routes.PRACTICE_PROGRESS -> practice(container) { ProgressScreen.render(container) }
            Routes.PRACTICE_FIND_THE_VERSE -> practice(container) { FindTheVerseScreen.render(container) }
            // Anyone may join: the server knows whether a game is open.
            Routes.PLAY -> if (Session.booted) PlayScreen.render(container, currentParams()["code"]) else container.wakingSpinner()
            Routes.HOST -> hosting(container) { HostScreen.render(container) }
            Routes.HOST_GAME -> hosting(container) { HostGameScreen.render(container) }
            Routes.QUESTIONS_NEW -> gated(container, Permission.QUESTION_SUBMIT) {
                ContributeScreen.render(container)
            }
            Routes.QUESTIONS_MODERATE -> gated(container, Permission.QUESTION_MODERATE) {
                ModerateScreen.render(container)
            }
            Routes.ADMIN_SEASON -> gated(container, Permission.SEASON_MANAGE) {
                AdminSeasonScreen.render(container)
            }
            Routes.ADMIN_MATERIALS -> gated(container, Permission.SEASON_MANAGE) {
                AdminMaterialsScreen.render(container)
            }
            Routes.ADMIN_REGISTRATIONS -> feature(container, Session.registrationVisible) {
                gatedEventWide(container, Permission.REGISTRATION_MANAGE) {
                    AdminRegistrationsScreen.render(container)
                }
            }
            Routes.ADMIN_COUNTS -> feature(container, Session.registrationVisible) {
                gatedEventWide(container, Permission.REGISTRATION_MANAGE) {
                    AdminCountsScreen.render(container)
                }
            }
            Routes.ADMIN_HOUSING -> feature(container, Session.registrationVisible) {
                gatedEventWide(container, Permission.REGISTRATION_MANAGE) {
                    AdminHousingScreen.render(container)
                }
            }
            Routes.ADMIN_TRIBES -> feature(container, Session.registrationVisible) {
                gatedEventWide(container, Permission.REGISTRATION_MANAGE) {
                    AdminTribesScreen.render(container)
                }
            }
            // Registrars prep tester IDs/nametags; graders need the ZipGrade export — either works.
            Routes.ADMIN_TESTERS -> feature(container, Session.registrationVisible) {
                gatedEventWideAny(
                    container, Permission.REGISTRATION_MANAGE, Permission.SCORE_ENTER,
                ) { AdminTestersScreen.render(container) }
            }
            Routes.ADMIN_USERS -> gated(container, Permission.USER_MANAGE) {
                AdminUsersScreen.render(container)
            }
            Routes.ADMIN_MERGE_PEOPLE -> feature(container, Session.registrationVisible) {
                gatedEventWide(container, Permission.REGISTRATION_MANAGE) {
                    AdminMergePeopleScreen.render(container)
                }
            }
            else -> {
                val section = StudySection.fromRoute(route)
                val quiz = QuizKind.fromRoute(route)
                val chapter = practiceChapterOf(route)
                when {
                    chapter != null -> practice(container) { ReviewScreen.render(container, chapter) }
                    // Before the season arrives, its chapters aren't known yet.
                    isPracticeRoute(route) && !Session.booted -> container.spinner()
                    isPracticeRoute(route) -> window.location.replace("#${Routes.PRACTICE}")
                    section != null -> DownloadsScreen.render(container, section) // a study section's page
                    quiz != null -> QuizScreen.render(container, quiz, currentParams())
                    else -> window.location.replace("#${Routes.STUDY}") // unknown deep link → the overview
                }
            }
        }
    }

    /**
     * Renders [render] only when the signed-in user holds [permission]; otherwise the sign-in
     * screen takes the whole route (no disabled-but-visible affordances, per the redesign).
     * The hash stays on the gated route, so signing in re-renders straight into the destination.
     */
    private fun gated(container: HTMLElement, permission: Permission, render: () -> Unit) {
        val user = Session.user
        if (user != null && permission in user.permissions) render()
        else AuthScreen.render(container, gate = true)
    }

    /** Like [gated] but requires only a signed-in user, any permissions. */
    private fun signedIn(container: HTMLElement, render: () -> Unit) {
        if (Session.user != null) render() else AuthScreen.render(container, gate = true)
    }

    /** Practice: open this season, and for a signed-in account or a device handed to one person. */
    private fun practice(container: HTMLElement, render: () -> Unit) {
        if (!Session.booted) return container.spinner()
        feature(container, Session.practiceOpen) {
            if (PracticeDevice.isChildDevice) render() else signedIn(container, render)
        }
    }

    /** Hosting a live game: open this season, and for a signed-in account. */
    private fun hosting(container: HTMLElement, render: () -> Unit) {
        if (!Session.booted) return container.wakingSpinner()
        // A saved sign-in that is still there wasn't refused; the server just couldn't be asked about it.
        if (!Session.knowsSeason || (Session.user == null && Session.savedToken != null)) {
            container.child("p", text = "The server didn't answer. It may still be waking up.")
            container.child("button", "btn btn-primary", "Try again") { onClick { window.location.reload() } }
            return
        }
        // Whatever the setting, a host can finish a game that was open when it went off. The server knows who has one.
        feature(container, Session.liveGamesOpen || Session.user != null) { signedIn(container, render) }
    }

    /** Draws the current page again, for a screen that found the session has changed under it. */
    fun redraw() = render()

    /**
     * Renders [render] only while [visible] — a season feature toggle (or the admin preview
     * bypass; see Session). A dark feature shows a launch notice instead, so deep links from the
     * Hugo site land somewhere sensible before the feature goes live.
     */
    private fun feature(container: HTMLElement, visible: Boolean, render: () -> Unit) {
        if (visible) {
            render()
        } else {
            container.child("h1", "page-title", "Not open yet")
            container.child(
                "p", "text-muted",
                "This part of the app hasn't opened for the season — check back soon.",
            )
        }
    }

    /**
     * Like [gated], but requires [permission] via a GLOBAL or EVENT-scoped grant. A coach's
     * congregation-scoped REGISTRATION_MANAGE (which IS in the permission union [gated] checks)
     * deliberately does not qualify — mirrors the server's requireEventWidePermission.
     */
    private fun gatedEventWide(container: HTMLElement, permission: Permission, render: () -> Unit) {
        val user = Session.user
        if (user != null && hasEventWidePermission(user.roles, permission)) render()
        else AuthScreen.render(container, gate = true)
    }

    /** Like [gatedEventWide], but any one of [permissions] suffices. */
    private fun gatedEventWideAny(container: HTMLElement, vararg permissions: Permission, render: () -> Unit) {
        val user = Session.user
        if (user != null && permissions.any { hasEventWidePermission(user.roles, it) }) render()
        else AuthScreen.render(container, gate = true)
    }

}
