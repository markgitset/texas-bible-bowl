# Race

*Design document for the head-to-head race, stage 4 in [practice-and-games.md](practice-and-games.md), moved ahead of
the coach's corner: what we're building, what was decided, and why. Not a build plan. Change this in the same pull
request as anything that changes a decision here.*

Items marked † were filled in while writing rather than chosen by Mark, and are open to change.

## 1. Why

Every week Mark builds a Quizlet of chapter headings, cumulative through that week's reading, and his group races on
it, each kid on their own device. They like it because it's a race, and he likes it because it's self-paced and they
learn. The [live game](live-game.md) already replaces his Kahoots. This replaces the Quizlet.

**It works if** Mark stops making Quizlets, a race starts in under a minute, and kids who know fewer headings still
believe they can win.

**It has failed if** fast guessing beats knowing the headings, the same child always wins, or a kid who is behind
gives up.

**Not now:** the Find the Verse race with paper Bibles, separate pairs or brackets, racing at different times or without
a host, and Android screens (phones use the browser).

## 2. Approaches

| | Good | Bad |
|---|---|---|
| **A. A second kind of live game (chosen)** | One Host page and one Play page; joining, names, teams, ranges, music and the podium are already there | Changes code the current game depends on, so that game is retested each time |
| B. A page of its own | The current game stays untouched | Two places to host, and joining and reconnecting built twice |
| C. The race runs on each device | Keeps going through a dropped connection | The right answers would be on the kids' devices, and progress could be faked |

Mark also chose one race for everyone over separate pairs. It is simpler to run and works for any number; with two
players it is one-on-one.

## 3. The race

- **First to 10 right in a row wins.** A miss sends a player back to where they started: 0, or their head start.
- **Everyone goes at their own pace.** A right answer brings the next question at once. The first tap is final.
- **Each player gets their own order,** so a neighbor's screen is little help.
- **After a miss,** the phone shows the right answer for three seconds, then goes on. The missed question comes back
  after four others.
- Nobody sees a question again until they have been through all of them, apart from the ones they missed. Then they are
  mixed again.†
- **There is no time limit on a question.** Stopping to think only costs time.
- Everyone starts together, after a 3-2-1.†

**When it ends**

1. The first player to get 10 in a row wins, and a clock gives everyone else **one more minute**.
2. The race ends when the minute does, or sooner if everyone connected has finished.†
3. If nobody is getting there, the host can tap **Last minute** at any time. It starts the same clock.

**Places:** whoever reached 10, in the order they got there, then everyone else by their longest streak during the race,
head start included. A late miss doesn't undo a good run. Equal streaks share a place.†

## 4. Head starts

- A player with a head start of 3 begins at 3 in a row, and a miss takes them back to 3, not 0. This was Mark's idea.
- **The race needs them.** This is how many questions it takes, on average, to finish from each starting point, if
  someone's chance of being right never changed. Real numbers should be lower, since missed questions come back and
  get learned.

| Usually right | From 0 | From 2 | From 3 | From 5 |
|---|---|---|---|---|
| 90% | **19** | 13 | 11 | 7 |
| 80% | 42 | **25** | 19 | 10 |
| 70% | 115 | 54 | **37** | 16 |
| 55% | 875 | 263 | 144 | **42** |

- Knowing more still wins more often, and everyone is in reach. The app picks from the same expected share right that
  the live game keeps:†

| Expected right | Starts at | Which is where a new player begins if they are |
|---|---|---|
| 90% or more | 0 | |
| 85–89% | 1 | Adult |
| 75–84% | 2 | Senior |
| 65–74% | 3 | Junior |
| 60–64% | 4 | |
| Under 60% | 5 | Elementary, or too young for a division |

- Guests start at 0. The host can tap any name in the lobby to change theirs, as in the live game: none, small (2),
  medium (3) or large (5).† The host can also turn head starts off for everyone.
- A team starts from the average of its members' expected shares.†
- **Only a first try at each question** moves someone's expected share, because repeats are easier. As in the live
  game, it takes at least 10 of them, played alone, and moves at most 5 percentage points a race.
- **A simulation of four players** who usually get 90%, 80%, 70% and 55% right, answering equally fast, says how often
  each would win. The ranges run from nobody learning anything during a race to half of all misses being learned:

| | 90% | 80% | 70% | 55% | Usual time to a winner |
|---|---|---|---|---|---|
| With head starts | 33–48% | 25–26% | 14–19% | 12–23% | About a minute |
| Without | 64–73% | 21–24% | 5–10% | 1–2% | A minute and a half |

- These numbers are a starting point, and the simulation is only as good as its guesses. One race in ten took over two
  minutes with learning, and over eight without, which is what **Last minute** is for. After a few real races, check
  whether the same people always win.

## 5. Hosting

```
 Kind of game:   ( Question by question )  (•Race•)

 This week's reading:   Acts  9:1  to  9:31

 [✓] Chapter headings
     ( This week ) (•Cumulative•) ( Entire study set )   Acts 1–9
 [ ] What happens
 [ ] Study guide questions
 [ ] Fill in the blank

 Head starts: on

 [Preview questions]                 [Start]
```

- **Chapter headings, cumulative,** is what a race asks at first. The host can tick any of the other kinds.
- A race uses every question in the range, up to 200 chosen at random.† The number of questions, time to answer, pace
  and speed points don't apply, so they aren't shown.
- With fewer than 10 questions the page says how few there are, and that they will repeat. It needs at least 5.†
- The two kinds of game remember their settings separately, except this week's reading, which they share.†

## 6. On screen

```
 BIG SCREEN                                A PLAYER'S PHONE

 Ruth   ███████░░░   7                     Which chapter is
 Sam    ▓▓███░░░░░   5                     "The Ascension" in?
 Eli    ▓▓▓░░░░░░░   3
 Joel   ▓▓▓▓▓█░░░░   6                     [ 1 ]  [ 2 ]
                                           [ 3 ]  [ 4 ]
 ▓ = head start, never lost
                      [Last minute]        5 in a row
```

- **The big screen shows everyone's streak,** and shows it drop, but never which question was missed. Head starts have
  no skill label.
- **Names stay in one order for the whole race,**† so nobody sits at the bottom. With many players the tracks go into
  columns and shrink; the screen never scrolls.
- When someone wins, the big screen says so and every screen shows the minute counting down.
- **A right answer is green and a miss is red,** with a check or a cross, as in the live game.
- Whoever finishes sees their place on their phone and waits for the podium.†
- **Music:** the thinking tune plays all through the race and quickens in the last minute. It never stops.†

**Afterward**

- **The podium** is the live game's: third, second, then first, with a name's longest streak where its points would be.
- **Two awards ignore head starts:**† most right answers, and most comebacks, meaning questions missed and later
  gotten right.
- **The most missed questions,** up to five, are listed with their answers and no names.† A race has no pause to talk
  about an answer, so this is the time to do it.
- **Race again** keeps the players, starts everyone over and mixes the questions again. **New game** returns to the
  settings.

## 7. Joining and leaving

- Joining is the live game's: `/play`, a 5-digit code, a guest's first name, and one device for each player or team.
- People can join late, until the last minute starts. After that they wait for the next race.†
- **A phone that drops out** comes back to the same question with its streak.
- **If the big screen drops out,** the race goes on, since nobody needs the host to play.† The podium waits for it.
- **If a server stops,** another carries the race on. If none was running when the last minute should have ended, the
  minute starts again once one is back.†

## 8. What it remembers

- **A miss goes into a signed-in player's daily review,** at any point in the race. A right answer counts only on the
  first try, by the live game's rules.†
- Only first tries add to the question totals.†
- Teams and guests are treated as in the live game, and everything about the race is erased when the game is.
- The privacy page changes in the same release: the big screen shows every player's streak, not only the top five.

## 9. Limits that must hold

- **The right answer goes to a player only after they have answered,** and only the server keeps streaks and places.
- **Nothing about a race is kept only in one server's memory.** Up to 50 devices answer whenever they like, so one
  player's answer must not hold up another's.
- **ESV licence:** a device gets at most one verse per question.
- **Any season's book,** and sets with several books.
- **A heading that appears in several places** accepts any of them, as everywhere else.
- **The live games launch setting** covers races too. The question-by-question game must work exactly as it does now.
