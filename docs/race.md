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

**Not now:** the Find the Verse race with paper Bibles, separate pairs or brackets, racing at different times or
without a host, and Android screens (phones use the browser).

## 2. Approaches

| | Good | Bad |
|---|---|---|
| **A. A second kind of live game (chosen)** | One Host page and one Play page; joining, names, teams, ranges, music and the podium are already there | The race needs its own rules and its own way of saving answers, beside code the current game depends on, so that game is retested each time |
| B. A page of its own | The current game stays untouched | Two places to host, and joining and reconnecting built twice |
| C. The race runs on each device | Keeps going through a dropped connection | The right answers would be on the kids' devices, and progress could be faked |

Mark also chose one race for everyone over separate pairs. It is simpler to run and works for any number; with two
players it is one-on-one.

## 3. The race

- **First to 10 right in a row wins,** or whatever number the host sets, from 5 to 20.† The rest of this document says 10. A
  miss sends a player back to where they started: 0, or their head start.
- **Everyone goes at their own pace.** A right answer brings the next question at once, with a brief green check above
  it. The first tap is final, but taps in the first 0.4 seconds of a question are ignored, so a double tap can't end a
  streak.†
- **New questions come in the same order for everyone,** with the kinds mixed, so that nobody draws the harder ones. It is
  a new order each race. Players drift apart once one goes faster or gets a missed question back. Until then a neighbor's
  screen can help. Mark chose the even race over that.
- **After a miss,** the phone shows the choices where they were for three seconds, with a check on the right one and a
  cross on the player's, as in the live game. Then it goes on. The server holds the pause, so reloading the page doesn't
  skip it.
- **The missed question comes back after four others,** and again if it is missed again. With few questions it may
  come sooner, but never twice running.† Otherwise nobody sees a question again until they have been through all of
  them.
- **There is no time limit on a question.** Stopping to think only costs time.
- Everyone starts together, after a 3-2-1.†

**When it ends**

1. The first player to get 10 in a row wins, and a clock gives everyone else **one more minute**.
2. The race ends when the minute does, or sooner once everyone still racing has finished or been gone for 10 to 17 seconds.†
3. If nobody is getting there, the host can tap **Last minute** at any time. It starts the same clock, and the big
   screen says that the longest streak wins. The clock starts only once: someone reaching 10 during it doesn't add
   time.†

**Places:** whoever reached 10, in the order their answers arrived, then everyone else by their longest streak during
the race, head start included. A late miss doesn't undo a good run. Equal streaks share a place.† Someone with no
right answer in the race gets no place, which only their own phone says.†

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

- **When the host sets another number, the starts change with it,**† so that each player's race stays about as long,
  compared with the strongest player's, as it is at 10. Simply halving the starts for 5 in a row would let the weakest
  player win nearly half the time.

| In a row to win | 90% | 85% | 80% | 70% | 60% | 55% | Usual time to a winner |
|---|---|---|---|---|---|---|---|
| 5 | 0 | 0 | 0 | 0 | 1 | 2 | Half a minute |
| 7 | 0 | 0 | 1 | 1 | 2 | 3 | 40 seconds |
| 10 | 0 | 1 | 2 | 3 | 4 | 5 | A minute |
| 15 | 0 | 2 | 4 | 6 | 8 | 9 | 2 to 4 minutes |
| 20 | 0 | 4 | 7 | 9 | 11 | 13 | 3 to 8 minutes |

- Guests start at 0. The host can tap any name in the lobby to change theirs, as in the live game: none, small, medium
  or large, which are the 80%, 70% and 55% starts.† The host can also turn head starts off for everyone. Head starts are fixed once a race
  begins.†
- A team starts at the average of its members' starting places, rounded, with guests as 0.†
- **They shrink as someone improves.** After a race, the expected share moves toward how they did on their **first
  tries**, because repeats are easier. It takes 10 first tries, added up over the races of one open game, or finishing
  a race.† Without that last rule, a kid who won cleanly from 5 would have only 5 answers, and would keep the head
  start forever.
- The races of one open game move it at most 5 percentage points, however many there are,† and only for someone playing
  alone. A first try is the first time a player meets a question since the game was opened, in either kind of game.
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

 Right in a row to win:  10        Head starts: on

 [Preview questions]                 [Start]
```

- **Chapter headings, cumulative,** is what a race asks at first. The host can tick any of the other kinds.
- A race uses every question in the range, up to 200.† Beyond that they are chosen at random, evenly from each kind.
  The number of questions, time to answer, pace and speed points don't apply, so they aren't shown.
- **At most 20 of them may be worded as a verse,**† because a race can show questions faster than a host would, and
  the ESV licence limits how much text goes out. That includes What happens, for headings nobody has written events for.
- **Early weeks need more than headings.** When a reading covers only a chapter or two, there are few headings, and
  almost every answer is "1" or "2". A race needs at least 5 questions and 4 different answers. With fewer, the page
  says so and offers to add **What happens**.†
- Preview lists the questions. They can't be swapped, since a race uses all of them.†
- The two kinds of game remember their settings separately, except this week's reading, which they share.† A race
  doesn't affect which questions the other kind of game picks next.

## 6. On screen

```
 BIG SCREEN                                A PLAYER'S PHONE

 Ruth   ███████░░░   7                     Which chapter is
 Sam    ▓▓███░░░░░   5                     "The Ascension" in?
 Eli    ▓▓▓░░░░░░░   3
 Joel   ▓▓▓▓▓█░░░░   6                     [ 1 ]  [ 2 ]
                                           [ 3 ]  [ 4 ]
 ▓ = head start, never lost
                      [Last minute]        5 of 10
```

- **The big screen shows everyone's streak,** and shows it drop, but never which question was missed. The
  question-by-question game never shows who missed. A race can't hide it, and the drops are part of the fun. Head
  starts have no skill label.
- The tracks are as long as the number to win.
- **Phones say "5 of 10",** and after a miss "Back to 3", since with a head start it isn't really 5 in a row.
- **Names stay in one order for the whole race,**† so nobody sits at the bottom. With many players the tracks go into
  columns and shrink; the screen never scrolls. The address and code stay up until the last minute, for latecomers.
- When someone wins, the big screen says so and every screen shows the minute counting down.
- **Last minute** is a button only, with no key, because it can't be undone. The countdown takes its place.†
- **A right answer is green and a miss is red,** with a check or a cross, as in the live game.
- Whoever finishes sees their place on their phone and waits for the podium.†
- **Music:** the thinking tune plays all through the race, a step quicker in the last minute and quicker still in its
  last ten seconds. It never stops.†

**Afterward**

- **The podium** is the live game's: third, second, then first. Finishers show their time, and anyone else their
  longest streak.† Each also shows the percent of their answers that were right, repeats included.
- **Two awards ignore head starts:**† most answered right, and best comeback, for the most questions missed and later
  gotten right. The comeback shows a name but no number, since the winner of it may not be on the podium.
- **The most missed questions,** up to five, then get a screen of their own, with their answers and no names.† They
  are chosen by the share of players who missed them on the first try. A question that only one player was asked
  comes after the others. A race has no pause to talk about an answer, so
  this is the time to do it.
- **Race again** goes back to the lobby with the same players, so the host can let people in and change head starts.
  One tap starts it, with the questions mixed again. **New game** returns to the settings.

## 7. Joining and leaving

- Joining is the live game's: `/play`, a 5-digit code, a guest's first name, and one device for each player or team.
- People can join late, and start at once with their head start. Anyone who joins after the last minute begins waits
  for the next race, with no track and no place in this one.†
- **A phone that drops out** comes back to the same question with its streak.
- **A player the host removes** disappears, and everyone behind them moves up a place. If they had won, the clock goes
  on.†
- **If the big screen drops out,** the race goes on, since nobody needs the host to play.† The podium waits for it.
- **If a server stops,** another carries the race on. If none was running when the 3-2-1 or the last minute should
  have ended, it starts again once one is back.† Time lost in the middle of the minute isn't given back.

## 8. What it remembers

- **A miss goes into a signed-in player's daily review,** at any point in the race. A right answer counts only on the
  first try, by the live game's rules.†
- Each answer is recorded as it is given, so ending a race early loses nothing.
- Only first tries add to the question totals.† Time taken counts as at most a minute, since a phone may be left on a
  table.†
- Teams and guests are treated as in the live game, and everything about the race is erased when the game is.
- The privacy page changes in the same release: the big screen shows every player's streak, not only the top five.

## 9. Limits that must hold

- **The right answer goes to a player only after they have answered,** and only the server keeps streaks and places.
- **A slow connection costs as little as possible.** The reply to an answer brings the next question with it, so
  nobody waits for the big screen or for a live connection. The big screen may be half a second behind.
- **Nothing about a race is kept only in one server's memory.** Up to 50 devices answer whenever they like, so one
  player's answer must not hold up another's. Tested with 50 on two servers before release.
- **ESV licence:** a device gets at most one verse per question.
- **Any season's book,** and sets with several books.
- **A heading that appears in several places** accepts any of them, as everywhere else.
- **The live games launch setting** covers races too. The question-by-question game must work exactly as it does now.
