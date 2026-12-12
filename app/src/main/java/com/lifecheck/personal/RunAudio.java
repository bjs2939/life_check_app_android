package com.lifecheck.personal;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.media.SoundPool;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import java.util.Locale;

final class RunAudio {
    static final int COMPLETION_AUDIO_MS = 650;
    private final TextToSpeech speech;
    private int volume = 100;
    private final android.content.SharedPreferences settings;

    boolean enabled(String key) {
        return settings.getBoolean(key, true);
    }

    void setEnabled(String key, boolean enabled) {
        settings.edit().putBoolean(key, enabled).apply();
        if (enabled) return;
        switch (key) {
            case "voice": stopVoice(); break;
            case "beeps":
                if (tones != null && playback != 0) tones.stop(playback);
                break;
            case "duck": releaseVoiceFocus(); break;
            default: break;
        }
    }
    private final AudioManager audioManager;
    private final AudioFocusRequest duckRequest;
    private boolean holdsAudioFocus;
    private String fallbackRequest;
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stopVoice();
        }
    };
    private SoundPool tones;
    private int cue;
    private int finish;
    private int complete;
    private int playback;
    private boolean ready;
    private boolean closed;
    private String pending;
    private final java.io.File cache;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.media.MediaPlayer player;
    private android.media.audiofx.LoudnessEnhancer gain;
    private java.io.File voiceFile;
    private String request;
    private String voiceText;
    private int requestNumber;

    RunAudio(Context context) {
        settings = context.getSharedPreferences("playback_settings", Context.MODE_PRIVATE);
        cache = context.getCacheDir();
        audioManager = context.getSystemService(AudioManager.class);
        duckRequest = Build.VERSION.SDK_INT >= 26 ? new AudioFocusRequest.Builder(
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(voiceAttributes()).setOnAudioFocusChangeListener(focusListener, main).build()
                : null;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            tones = new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attributes).build();
            cue = tones.load(context, R.raw.interval_cue, 1);
            finish = tones.load(context, R.raw.interval_finish, 1);
            complete = tones.load(context, R.raw.routine_complete, 1);
        } catch (RuntimeException unavailable) {
            // The visual countdown still works when the audio output is unavailable.
        }
        speech = new TextToSpeech(context, status -> {
            // Post so the engine has been assigned even if initialization fails immediately.
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> initialize(status));
        });
    }

    private void initialize(int status) {
        if (closed || status != TextToSpeech.SUCCESS) return;
        ready = speech.setLanguage(Locale.ENGLISH) >= TextToSpeech.LANG_AVAILABLE;
        if (!ready) return;
        Voice preferred = null;
        java.util.Set<Voice> voices = speech.getVoices();
        if (voices != null) {
            for (Voice voice : voices) {
                String name = voice.getName().toLowerCase(Locale.ROOT);
                if (voice.isNetworkConnectionRequired() || !"en".equals(voice.getLocale().getLanguage())) continue;
                if (name.contains("female") || name.contains("-f-") || name.contains("#female")) {
                    preferred = voice;
                    break;
                }
            }
        }
        if (preferred != null) speech.setVoice(preferred);
        // Avoid sending personal task names to a network-only voice.
        Voice selected = speech.getVoice();
        if (selected == null || selected.isNetworkConnectionRequired()) {
            ready = false;
            if (voices != null) {
                for (Voice voice : voices) {
                    if (!voice.isNetworkConnectionRequired() && "en".equals(voice.getLocale().getLanguage())
                            && speech.setVoice(voice) == TextToSpeech.SUCCESS) {
                        ready = true;
                        break;
                    }
                }
            }
        }
        speech.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) { main.post(() -> {
                if (id.equals(fallbackRequest)) clearVoice();
                else playVoice(id);
            }); }
            @Override public void onError(String id) { main.post(() -> {
                if (id.equals(fallbackRequest)) clearVoice();
                else fallbackVoice(id);
            }); }
        });
        if (pending != null) announce(pending);
    }

    void announce(String task) {
        if (volume == 0 || !enabled("voice")) return;
        pending = task;
        if (!ready) return;
        pending = null;
        speech.stop();
        clearVoice();
        request = "boosted-" + ++requestNumber;
        voiceText = task;
        try {
            voiceFile = java.io.File.createTempFile("lifecheck-voice-", ".wav", cache);
            if (speech.synthesizeToFile(task, new android.os.Bundle(), voiceFile, request) != TextToSpeech.SUCCESS) {
                fallbackVoice(request);
            }
        } catch (java.io.IOException | RuntimeException unavailable) {
            fallbackVoice(request);
        }
    }

    private void playVoice(String id) {
        if (!id.equals(request) || closed || volume == 0) return;
        try {
            player = new android.media.MediaPlayer();
            player.setAudioAttributes(voiceAttributes());
            player.setDataSource(voiceFile.getAbsolutePath());
            player.setOnPreparedListener(prepared -> {
                if (player != prepared) return;
                try {
                    gain = new android.media.audiofx.LoudnessEnhancer(prepared.getAudioSessionId());
                    gain.setTargetGain(1200);
                    gain.setEnabled(true);
                } catch (RuntimeException unavailable) {
                    if (gain != null) gain.release();
                    gain = null;
                }
                prepared.setVolume(volume / 100f, volume / 100f);
                requestVoiceFocus();
                try {
                    prepared.start();
                } catch (RuntimeException unavailable) {
                    fallbackVoice(id);
                }
            });
            player.setOnCompletionListener(finished -> {
                if (player == finished) clearVoice();
            });
            player.setOnErrorListener((ignored, what, extra) -> {
                fallbackVoice(id);
                return true;
            });
            player.prepareAsync();
        } catch (java.io.IOException | RuntimeException unavailable) {
            fallbackVoice(id);
        }
    }

    private void fallbackVoice(String id) {
        if (id == null || !id.equals(request)) return;
        String task = voiceText;
        clearVoice();
        if (closed || volume == 0) return;
        android.os.Bundle params = new android.os.Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume / 100f);
        String fallbackId = "fallback-" + ++requestNumber;
        fallbackRequest = fallbackId;
        requestVoiceFocus();
        if (speech.speak(task, TextToSpeech.QUEUE_FLUSH, params, fallbackId) != TextToSpeech.SUCCESS) {
            clearVoice();
        } else {
            main.postDelayed(() -> {
                if (fallbackId.equals(fallbackRequest)) stopVoice();
            }, 30000);
        }
    }

    private static AudioAttributes voiceAttributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    private void requestVoiceFocus() {
        if (!enabled("duck") || holdsAudioFocus || audioManager == null) return;
        int result = Build.VERSION.SDK_INT >= 26 ? audioManager.requestAudioFocus(duckRequest)
                : audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        holdsAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void releaseVoiceFocus() {
        if (!holdsAudioFocus) return;
        holdsAudioFocus = false;
        if (Build.VERSION.SDK_INT >= 26) audioManager.abandonAudioFocusRequest(duckRequest);
        else audioManager.abandonAudioFocus(focusListener);
    }

    private void stopVoice() {
        pending = null;
        if (ready) speech.stop();
        clearVoice();
    }

    private void clearVoice() {
        request = null;
        fallbackRequest = null;
        voiceText = null;
        if (gain != null) {
            gain.release();
            gain = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        if (voiceFile != null) {
            voiceFile.delete();
            voiceFile = null;
        }
        releaseVoiceFocus();
    }

    void beep(int seconds) {
        play(seconds == 0 ? finish : cue);
    }

    void routineComplete(long eventTime) {
        if (System.currentTimeMillis() - eventTime < 500) play(complete);
    }

    private void play(int sound) {
        if (enabled("beeps") && tones != null && volume > 0) {
            float level = volume / 100f;
            playback = tones.play(sound, level, level, 1, 0, 1f);
        }
    }

    int volume() {
        return volume;
    }

    void setVolume(int value) {
        volume = value;
        if (volume == 0) silence();
        else {
            if (tones != null && playback != 0) tones.setVolume(playback, volume / 100f, volume / 100f);
            if (player != null) player.setVolume(volume / 100f, volume / 100f);
        }
    }

    void silence() {
        stopVoice();
        if (tones != null && playback != 0) tones.stop(playback);
    }

    void close() {
        closed = true;
        silence();
        speech.shutdown();
        if (tones != null) tones.release();
    }
}
