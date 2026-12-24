# Practice and games: roadmap, and the design for stage 1

*Status: waiting for Mark's approval. Nothing here is built yet.*

"Decided" means Mark chose it. "My call" means it was filled in while writing and is open to change.

## Why

Mark drills his kids on Bible Bowl with Kahoot, Quizlet and Blooket. Exporting and importing the
material is a chore, keeping it current is another, and none of the three works quite the way he
wants. This replaces them with practice and games inside the TBB app, on material the app already has.

The order of priorities is decided: **learning first, fun second, test scores third.**

## Goals

- The app remembers what each person knows and brings back what they are weak on.
- Kids get the games they already like: classic Kahoot-style, head-to-head races, stealing, and Match.
- No exporting, importing or keeping copies in step.
- It works for 3rd grade through adult, in any season's book.

## Not goals

- Copying Kahoot, Quizlet or Blooket feature for feature.
- Coins, shops or avatars.
- Teaching what a passage means. That stays with parents and classes.
- Android versions of the new screens. Web comes first; phones use the browser.
- Offline play. ESV text stays on the server.

It has failed, even if it all works, if it becomes one more thing Mark has to maintain, or if winning
depends on tapping fast more than on knowing the text.

## Approaches considered

| | What it is | Trade-off |
|---|---|---|
| A | Add a Play page to today's app | Least work, but the current quizzes would still forget everything |
| B | Rebuild the study side around each person | One shared memory behind every game, but the quiz screens get replaced |
| C | A separate games site | Total freedom, but a second site and login to maintain |

**Decided: B, reached gradually from A.** New areas go in beside the current site, which stays as it
is. When Mark judges a new piece better than the old one, the old one's links are pointed at it. The
current quizzes would be first.

## Where it ends up

- **Today:** the daily review.
- **Play:** live games and solo games.
- **Progress:** what each person knows, chapter by chapter.
- **Library:** everything on the study pages now, still open without signing in.
- **Coach's corner:** host a practice, see what the group is weak on, add questions, set the schedule.

## Stages

Each stage gets its own design and approval before it is built.

1. **Profiles, memory, daily review, Progress, and solo Find the Verse.** Designed below.
2. **Live classic game and coach's corner.** A shared screen plus phones, up to 30 players, joined with
   a code. Speed is a small bonus the host can turn off. Groups arrive here: a name, a code and a list
   of people.
3. **Match and Put in Order.**
4. **Head-to-head races,** one-on-one or teams, each player at their own pace, first to 10 right. A
   missed question comes back before you can finish. Includes a Find the Verse race with paper Bibles.
5. **Stealing game.** Only a right answer earns a chest or a steal, games are timed, and nobody can be
   wiped out.
6. **Mock tests,** in the real round formats.

### Decided for later stages

- **Handicap.** Everyone gets the same question, choices and clock. A head start comes from recent
  results, not age. It moves slowly, is capped, is shown to everyone before the game as a number with no
  skill label, and can be turned off. New players start from the grade their birthday implies.
- **Group games feed memory.** What someone with a profile misses goes into their own review. Nothing
  is saved for guests.
- **Coach questions.** A coach's new question is usable by their group at once, and also joins the
  site-wide approval queue. If it is rejected there, only the group keeps it.
- **Schedule.** A coach enters dates and chapters once. "Studied through" then moves by itself.
- **Who sees what.** Names appear only within a family or a live game. Congregations compare totals
  only. A coach sees each member's strong and weak chapters once the parent joins the group; other kids
  never do. Real competition scores are untouched by any of this.

### What the real rounds look like

The 2017 Acts test posted under Practice Tests answers most of the format questions:

| Round | Format in 2017 |
|---|---|
| 1 | A quotation, often part of a verse; write chapter and verse |
| 2 | Finish the sentence; 3 choices |
| 3 | Finish the sentence; 3 choices, then "all of these" and "none of these" |
| 4, 5 | A quotation or heading; 4 neighboring chapters, then "none of these" |
| Power | Match people, places and numbers to descriptions, and adjectives to nouns; put 4 words in the order they appear |

So **Match and Put in Order drill the Power Round directly.** The question bank's "Fact Finder" label
came from the import and does not mean its questions are in Round 2 form. Stage 1 treats them all as
general detail questions. Mark still needs to confirm that current tests look like this one.

---

# Stage 1

## What people see

```
TODAY       Sam ▾    streak: 4 days
            15 to review · 5 new                [Start]
            Studied through chapter 9 ▾
            Find the Verse (get your Bible)     [Start]

PROGRESS    Ch 1 ████  2 ███░  3 ██░░  4 ░░░░ ...
            Chapter 3
              Headings          2 of 2
              Places            1 of 2
              Details           4 of 10
              Fill in the blank 0 of 5          [Practice this]
```

### Profiles

- A signed-in adult adds profiles: a **nickname and a birthday**. The birthday gives the division,
  using the season rule registration already uses, and the division is shown on the profile.
- An adult who wants to practice adds a profile for themselves and ticks "adult" instead of giving a
  birthday.
- Kids pick their name from a list. No password or PIN. The device remembers the last one picked.
- A child too young to compete can still have a profile; it shows no division.
- Profiles can be edited or deleted. Deleting asks first, and erases the practice history.
- My calls: nicknames up to 30 characters, 12 profiles per account.

### Daily review

- **20 questions**, only from chapters up to "studied through", which a parent or the kid sets. A new
  profile asks for it before the first review.
- Up to 15 are due for review, weakest first. The rest are new. If there aren't enough of one kind, the
  other fills in. If there are fewer than 20 altogether, the session is shorter and still counts.
- New material comes from the most recently studied chapter first, in the decided order: headings,
  places, details, then fill in the blank.
- A missed question shows the right answer and its reference, then comes back later in the same
  session, up to twice. Only the first answer counts toward memory.
- Leaving partway keeps every answer. Coming back the same day picks up where you left off.
- Overdue questions beyond 20 wait. The page never shows a growing backlog.

| Kind | Question | What is remembered |
|---|---|---|
| Heading | Which chapter is this heading in? | Each heading |
| Place | Which heading is this verse under? A different verse each time | Each heading's section |
| Detail | A question from the bank, as written | Each question |
| Fill in the blank | A verse with one word missing, four choices | Each verse |

Heading questions start as multiple choice. Once someone has been right twice, they type the chapter.

**Fill in the blank,** for example (Acts 16:31, ESV):

> "Believe in the Lord Jesus, and you will be ______, you and your household."

The missing word is a name, place, number or other word from the app's word lists, or a word that
appears only once in the book. Wrong choices come from the same list and are never another word in that
verse. A verse with no suitable word is not used.

### Memory

Every remembered item has a level from 0 (new, or just missed) to 5.

- Right when it is due: up one level. Right before it is due: no change.
- Wrong at any time: back to level 0, and due again tomorrow.
- After levels 1 to 5 it comes back in 1, 2, 5, 10 and 21 days.
- **Strong** means level 3 or higher: right on three separate days.

### Progress

- One box per chapter. It fills with the average of the four kinds, each measured by how much is strong.
- Headings and places count everything in the chapter. Details need 10 strong questions and fill in the
  blank needs 5 strong verses, or all of them if the chapter has fewer.
- Those targets are set so a season is enough. For Acts they come to 590 items, or about 1,770 right
  answers, against about 1,800 daily questions between January 1 and the event. Measuring against all
  1,647 bank questions would mean nobody ever filled a chapter.
- **Practice this** starts up to 20 questions from that one chapter. They count toward memory, not
  toward the streak.
- A parent sees every profile on their account. Nobody else sees any.

### Streak

- Finishing one daily review counts the day. Days run on Central time.
- One missed day in a Sunday-to-Saturday week is forgiven. A second one that week ends the streak.
- The number shown is days practiced, not days elapsed.

### Find the Verse

- Ten quotations, one at a time, found in a **paper Bible**. Type the chapter and verse.
- Quotations are chosen the way the app's Round 1 practice tests choose them, from studied chapters.
- A clock counts up beside the real test's pace: 40 in 25 minutes, or about 38 seconds each. It never
  cuts anyone off.
- If the wording occurs in several verses, each is right, and all are shown afterward.
- It keeps the score and average time of each run, shown on Progress. It does not affect the daily
  review, because looking something up is a different skill from remembering it.

## Rules that must hold

- **Repeated wording:** a repeated heading or verse is asked once, every place counts as right, no
  other right place is offered as a wrong choice, and all places are shown.
- **ESV licence:** these screens get text only for the questions being asked, never more than 20 verses
  per request, and only for signed-in accounts.
- **Any season's book:** chapters come from the study set, never from "1 to N". Memory belongs to a
  study set, so next year starts fresh and this year's is kept.
- **Changed questions:** a bank question that is no longer approved is skipped and stops counting.
- **Ownership:** the server checks that a profile belongs to the signed-in account on every request.

## Children's information

- An adult enters it, from their own account. Under-13s still cannot have accounts.
- Stored: nickname, birthday, chapter studied through, and practice results. Nothing else.
- Deleting an account, by its owner or by an administrator, erases its profiles and their history. This
  has to be done explicitly, because account rows are blanked rather than removed.
- The privacy page changes in the same release: what is stored, who sees it, how to delete it, and that
  the device remembers the last profile used.

## Turning it on

A season setting with three positions (my call, because Mark's group has to use it before everyone):

- **Off:** only administrators can open it, as registration works now.
- **By link:** any signed-in account can open it, but no menu shows it.
- **On:** it appears in the account menu and on the study page.

## How it gets built

Decided: web only. The rest are my calls.

- **Profiles are their own table,** not the registration people records. Those sit behind the
  registration switch and match people by congregation. An optional link can be added later.
- **Four tables, in one new migration:** profiles, items remembered, sessions, and Find the Verse runs.
  Each has an in-memory and a Postgres version, like the existing ones.
- **The rules are plain shared code** with no screen or database in them: levels and due dates, choosing
  a session, the streak, and chapter progress. They take the date as an input so tests can set it. The
  later games reuse them.
- **The server chooses sessions and keeps the levels.** The browser checks each answer, so feedback is
  instant, and sends it right away. A failed send is retried without stopping the session.
- **Asking and answering reuses the current quiz code** where it fits: chapter typing, answer sounds,
  keyboard shortcuts and the note about repeated wording.
- **Existing quizzes, study pages and links do not change.**

## How we'll know it works

- The shared rules have tests for each number above, including week boundaries, repeated wording, short
  sessions and a study set with several books.
- Server tests cover ownership, the setting's three positions, resuming a session, and both ways of
  deleting an account.
- Checked in a real browser at phone and laptop sizes, using only the keyboard as well as touch.
- Tried on staging by Mark's kids before "By link" is used in production.

## Left to the builder

Screen layout and wording within the site's current look, address names, table and column names, and how
wrong choices are picked within the rules above.

## Still open

- Do current tests match the 2017 formats? This affects stages 3 and 6, not stage 1.
- The children's privacy rule appears to exempt most nonprofits, but someone qualified should confirm it.
