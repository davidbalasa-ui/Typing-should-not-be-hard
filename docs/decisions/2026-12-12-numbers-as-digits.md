# Dictated numbers are written as digits

2026-12-12. David: "When I talk, it always makes the words for numbers and spells them out. I never spell the
numbers. I always type them."

## What was wrong

Parakeet writes numbers as words ("twenty five"), and Whisper often does. Only SenseVoice had its own switch
(`useInverseTextNormalization`). Nothing else turned words back into digits.

## What happens now

- `com.typebetter.dictation.SpokenNumbers` (plain Kotlin, `lib/typebetter`) rewrites a finished dictation:
  cardinals (25, 302, 25,000, 5 million), ordinals (21st, 10th), times (3:30, 7 PM, 10:05 AM, 6 o'clock),
  years (1984, 2026, 1905), decimals (3.14, 2.5 million), percents (50%), money ($20.50, $5 million, €10) and
  digit runs of three or more ("five five five one two three four" → 5551234). A model that wrote digits but
  spelled the unit gets it too ("25 percent" → 25%).
- Kept as words, because they are words more often than numbers: a lone "one" ("no one", "one of them",
  "the one"), ordinals first to ninth without a month ("first I went", "wait a second"; "May first" → May 1st),
  fractions ("two thirds", "one and a half"), "a million" said alone. "one" becomes 1 with a unit (1%, $1,
  1 PM), after a label word (page, step, number, room ...) or next to another number ("one or two" → 1 or 2).
- Times: an hour 1 to 12 followed by 10 to 59 is a time ("three thirty" → 3:30). "five oh five" is a time only
  with am/pm or a word like "at" before it; otherwise it is a code (505). A plain "am" followed by "I" is the
  verb. A final "p.m." keeps its dot when it ended the sentence.
- Years: 13 to 20 followed by 10 to 99 ("nineteen eighty four"); "eleven thirty" and "twelve fifteen" are
  times.
- Commas from five digits on (25,000), so years and four-digit numbers stay plain (2026, 1500).
- Wiring: `DictateController`, right after the transcript (and any auto-format) is final, before paragraphs,
  custom mappings and My fixes. All voice models and cloud providers go through it. Not for a live prompt's
  answer, not in a password field, only when the dictation language is English or left to detect.
- Setting: Dictate > Output > "Write numbers as digits", on by default.
