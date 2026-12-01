# One file per recording

**Problem (David, 2026-12-01).** On Parakeet, a long dictation sometimes ends with "No recording detected –
please speak a little longer", although he spoke loudly for 20 seconds in a quiet room.

**Cause.** Every recording was written to the same cache file, `dictate_audio.wav`, and every transcription
deletes its recording in its `finally`. Stopping a transcription (tapping the mic while it says
"Transcribing…") cancels the job, but an on-device decode is one native call that cannot be interrupted,
so the job's cleanup runs only when the decode returns. A recording started in the meantime was writing to
that same name; the late cleanup unlinked it, the recorder kept writing into a file nobody could open, and
the stop found no file and showed the message above.

Parakeet made the window wide: its catalog limit is 120 s, so below two minutes nothing is decoded while
the user speaks (the early decoder only takes over past one decode's worth), and the whole recording is
decoded after the stop. Whisper's limit is 28 s, so a long Whisper dictation was mostly decoded already.

**Checked and ruled out.** Both engines transcribe 15–28 s of loud, clipped speech in full through the
vendored sherpa-onnx 1.13.3 (desktop replay with the app's model files), and the silence gate finds
speech in all of it. The engines were never the problem.

**Decision.** Each recording gets its own file (`RecordingFiles.next`), so a late cleanup can only delete
its own. Leftovers are swept once they are six hours old (a recording being written is never that old), and
never the file a resend chip holds; interrupted recordings and history live outside the cache folder. Long-form cuts keep the recording's own name, and segment files are numbered process-wide for the same reason.

**Test.** `RecordingFilesTest`: a 25 s recording survives the previous dictation's cleanup landing
halfway through it, and the same sequence with one shared name loses it.
