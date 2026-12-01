# Parakeet decodes while you talk; a lost recording says why

**Asked (David, 2026-12-01).** "Why is Parakeet not transcribing as I talk?" He chose: transcribe in the
background while he talks, show the text once, fixed, after the stop (not live in the field).

**Before.** The early decoder (`LocalEarlyDecoder`) only answered recordings longer than one decode's
worth. That is 28 s for Whisper but 120 s for Parakeet, so every ordinary Parakeet dictation was decoded
whole after the stop.

**Decision.** For NeMo transducers (Parakeet) the early decoder answers from one window (12 s) on, so
only the last sentence or two is left at the stop. Whisper is unchanged: it pads every pass to 30 s, so
below 28 s a window costs as much as the whole clip and would only add seams.

**Cost, measured.** Desktop replay through sherpa-onnx 1.13.3 with the app's Parakeet TDT 110M files, a
62 s dictation with natural pauses, packed into 4 windows: 1.2 % WER in one pass, 4.2 % in windows. Apart
from names (wrong either way, and what My words fixes), the only difference was "tonight" written
"to night" at one cut. My words and My corrections still run on the whole text at the stop.

Windows hold only the speech the Silero VAD finds (with 0.2 s pads), as Whisper past 28 s always has;
a very quiet or isolated word the VAD rejects is not decoded. If the early decoder finds no speech at all,
the stop falls back to the old single pass. An overlapping transcription on a different model (a resend)
makes the two take turns with the recognizer, which costs time, not text.

**Lost recording.** A stop that finds no recording after 3 s or more now says "The recording was lost –
please try again. (Code Rn)" instead of "please speak a little longer", with a code saying why (see
`RecordingLostReason`), so a report from the phone names the cause.
