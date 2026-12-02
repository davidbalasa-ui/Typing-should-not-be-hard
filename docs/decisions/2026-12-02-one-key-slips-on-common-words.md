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
- After each of 20 common words (word-pair score in the margin, as in the keyboard): adds 1,288 right and
  5 wrong swaps over 29,699 slips the previous-word rule left alone; no German stand-in newly changed.
- Rejected: margin 1.5 (`wgo` meant `ago` became `who`), frequency floor 230 (German `sog` became `dog`).
