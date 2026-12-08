# Loose ends of learning (learning stage 4)

2026-12-08. Four findings of the full audit that were handed to the learning thread.

## A tapped word followed directly by a glide (A2-03)

Tapping `teh` and then gliding `quick` with no Space between gave `teh quick`: the tapped word was never
corrected, counted as used, learned, or offered as "+ word", because only Space and punctuation ended a word.

Now the glide ends it (`KeyboardManager.endTappedWordBeforeGlide`), with exactly what Space does (`endOfWord`),
then the capital its language insists on (`i` to I).

- Only a word whose every letter was a tap, standing at the cursor with nothing selected. A glided, picked,
  pasted or dictated word is not judged again, and neither is a word an undo has just put back.
- The ↶ chip for the correction is shown behind the glided word (`armUndoBehindGlide`). A tap puts the typed
  word back, leaves the glided word, and learns what any chip undo learns. Backspace does not take this
  correction back: after a glide it is meant for the glided word. If the glide brings its own correction (a My
  correction of the glided word), that one gets the chip instead.
- The strip is not asked again for the ended word, so the glide keeps its other readings.

## Misheard names counted as words the user uses (A3-14)

Every plain dictation was counted into the usage ranking before it was committed. "Strad", written by the speech
model for the My word Strahd at the start of a sentence, became one of the user's common words after three
dictations, and from then on was never turned into Strahd anywhere.

- Counting moved behind the commit (`DictateController`): a dictation that did not reach a field is not counted.
  A streamed dictation the user edited at the last moment is not counted either (the keyboard cannot say what
  of it stands).
- Words that may be one of the user's names misheard are left out (`HeardNameFixer.withoutSoundAlikes`): same
  sound as exactly one My word, and either unknown to the dictionary or a rare word written with a capital.
  Common words and lower-case words are counted as before.
- Not covered: a dictation the user deletes straight away is still counted.

## Deleting a learned word from My words (A4-05) and from Learned words (A4-20)

A word the keyboard promoted by itself after three sightings stayed marked as learned after it was deleted from
My words: still suggested, still never corrected, and unable to be learned afresh.

- `PersonalWords.removeWords` now also forgets the word in the learned-words store, in every language
  (`LearnedWordsStore.forgetWordsNamed`). The word starts from zero: typed three more times it is learned again.
- A rename that only changes capitals keeps what was learned.
- "Forget" on the Learned words screen removes the My words entry by the word itself, not by the phone's
  language, so it also works when the phone and the keyboard are set to different kinds of English.

## Tests

`HeardNameFixerTest` covers the counting rule. The other three changes are in the Android app module, which has
no unit test harness for the keyboard service or the Room stores; they are covered by review and the CI build.
