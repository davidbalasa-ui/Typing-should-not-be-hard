# One key off a very common word is fixed without help from the word before

David, 2026-12-02: "I have TBE in a sentence and it didn't correct it to 'the'."

## Cause

Space swaps a tap reading silently only when the fingers were close enough: 0.30 key-widths² per tap at
Balanced (`AutoCommitGate.allows`). A finger squarely on the next key costs 1.0, and on the key below 1.32
(`b` sits under `h`), but a three-letter word only buys 0.9. So `tbe`, `tge`, `rhe` and `thw` were offered
but never swapped, unless the previous word vouched for `the` (`in tbe` was already fixed). At the start of a
message, after a comma, or after a name or other word the pair table does not know, nothing did.

## Decision (`AutoCommitGate.allowsClearLead`)

At Balanced and Aggressive, for English, the taps' top dictionary reading is also swapped in when all of these hold:

- it costs at most 1.35 (one whole key off, sideways or straight up/down, nothing further);
- it is one of the most common words (frequency 240+ on the 128..255 scale);
- it is at least 2.0 ahead of the next reading (so `abd` → and/abs and `fot` → for/got stay offers);
- the word is not in capitals (an acronym), and a capitalised word only counts when it starts a sentence
  (text before is empty or ends in . ! ? or a new line); after a word, comma, colon or bracket it is a name;
- none of the user's own words is one edit away (those keep their own rules; the evidence is about the
  dictionary word only, as with the previous-word rule);
- the word-pair table does not speak against it: no previous word, a previous word it knows nothing
  after (a name, and only when the table loaded), or one it has seen the lead follow.

Cautious is unchanged.

## Measured (`ClearLeadEvalTest`, no previous word, Balanced)

- One-key slips of the 400 most common English words: fixed 67.5 % → 71.2 % (of 6,772), none newly wrong.
- German stand-ins for names and foreign words: none of 3,903 that the taps can read newly changed.
- After common words (word-pair score in the margin, as in the keyboard): slips after 8 common words, adds
  1,288 right and 5 wrong swaps over 29,699 the previous-word rule left alone; no German stand-in after any
  of 20 common words newly changed.
- Rejected then: ~~margin 1.5 (`wgo` meant `ago` became `who`)~~ (adopted 2026-12-03, below), frequency floor 230 (German `sog` became `dog`).

## Widened (David, 2026-12-03: "How do we up that 71%")

The biggest group still missed was a finger on the key diagonally above or below (`wdong`, `lifd`): 1.57,
over the 1.35 cap. David chose the wider of two offers: cap 1.6 (any one key off) and margin 1.5.

- No previous word: 67.5 % → 89.8 % fixed (was 71.2 %); 1 newly wrong (`wgo`, meant ago, read as who);
  4 of 3,903 German stand-ins changed (offen, orten → often; lese → less; euch → such).
- After common words: adds 7,617 right and 12 wrong of 29,699 slips (8 previous words); 72 of 78,060
  stand-in readings after 20 previous words (0.09 %) changed.
- The cap is on total excess tap distance in key-width² units, so one key beside (1.0) plus some
  off-centre taps also passes. On a layout with short rows (landscape) vertical distances are cheaper for
  every rule, this one included.
- Cap 1.6 with margin 2.0 alone would have been 86.7 % with 2 stand-ins changed.
