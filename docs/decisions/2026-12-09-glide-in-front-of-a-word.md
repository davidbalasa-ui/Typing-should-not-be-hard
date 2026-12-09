# A glide in front of a word keeps the two apart (audit A2-10)

2026-12-09. Asked for by David: "check for other improvements" to typing and spell check.

## What was wrong

With the cursor right in front of a word (`hello |world`), gliding `big` gave `hello bigworld`. A glide writes
its space in front of the glided word and only promises the one behind it (it is written with the next word).
A word that already stands behind the cursor never redeems that promise. Picking a word from the strip did not
have this problem, because the strip writes its space at once (`shouldMaterializePhantomSpace`).

## What happens now

- `EditorInstance.commitGesture` asks `glideNeedsSpaceBehind`: the glided word ends in a letter or digit, the
  text behind the cursor starts with one, and the language is written with spaces.
- Then the glide and a space are written as one edit (`AbstractEditorInstance.commitTextWithTailBehindCursor`),
  and the cursor is left between the glided word and that space: `hello big| world`. The glided word is still
  the word at the cursor, so its composing region, its Backspace undo, its alternatives in the strip and what
  is learned from it work as after any other glide. A letter typed next still gets its own space in front
  (`hello big x world`); a second glide lands as `hello big next| world`.
- One edit, one update from the app: the space is committed with cursor position 0, which leaves the cursor in
  front of it, so no separate cursor move is sent.

## Covers

Glide only. Typing and dictation do not have this gap: a typed word gets its space from the space bar, and
dictation spaces its text against both sides already.

## Limits

- Not when the glide also corrects a word tapped right before it (the tapped word then ends at the cursor, so
  text right behind it would be the rest of the same word).
- Backspace right after such a glide takes the glided word away and leaves the space that was added.

## Not verified here

`glideNeedsSpaceBehind` has unit tests (`MaterializedPhantomSpaceTest`). The write itself can only be seen on
a phone: put the cursor in front of a word, glide a word, expect `hello big world`.
