package com.example.shareboxapp.ui;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import com.example.shareboxapp.databinding.DialogVoiceInputBinding;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.annotation.NonNull;

import com.example.shareboxapp.R;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

public final class VoiceInputController implements DefaultLifecycleObserver {
    private static final Pattern CONSTRAINT = Pattern.compile(
            "(?iu)(?:^|\\s)(?:ở|tại|gần|dưới|trên|từ|đến|triệu|nghìn|ngàn|đồng|giá|ngày|mai|"
            + "hôm nay|cuối tuần|thứ|rảnh|trống|hà nội|đà nẵng|hcm|hồ chí minh|sài gòn|quận|huyện|"
            + "\\d+[.,/\\d]*(?:k|tr|đ|vnd)?)(?:\\s|$)");
    private final Page page;
    private final ActivityResultLauncher<String> permission;
    private final ActivityResultLauncher<Intent> external;
    private Consumer<String> deliver;
    private Dialog dialog;
    private ValueAnimator pulse;
    private SpeechRecognizer recognizer;
    private final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable noSpeech = () -> {
        close();
        error(R.string.voice_empty);
    };
    private final Runnable unavailable = this::fallback;

    public VoiceInputController(Page page) {
        this.page = page;
        permission = page.registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (deliver == null) return;
            if (granted) listen();
            else error(R.string.voice_denied);
        });
        external = page.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (deliver == null) return;
            Intent data = result.getData();
            if (result.getResultCode() == Activity.RESULT_OK && data != null)
                finish(data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS));
            else error(R.string.voice_empty);
        });
    }

    public void attachSearch(LinearLayout bar, ShareBoxViewModel vm, Consumer<String> filter) {
        attach(bar, bar.getChildCount(), R.string.voice_search, query -> {
            if (query.split("\\s+").length <= 3 && !CONSTRAINT.matcher(query).find()) {
                filter.accept(query);
            } else if (vm.askCatalog(query)) {
                page.open(R.id.ai_chat);
            } else error(R.string.voice_wait);
        });
    }

    public void attachAssistant(LinearLayout bar, Consumer<String> send) {
        attach(bar, bar.getChildCount() - 1, R.string.voice_assistant, send);
    }

    private void attach(LinearLayout bar, int index, int label, Consumer<String> callback) {
        deliver = callback;
        page.getViewLifecycleOwner().getLifecycle().addObserver(this);
        View button = page.getLayoutInflater().inflate(R.layout.component_voice_input, bar, false);
        button.setContentDescription(page.getString(label));
        button.setOnClickListener(v -> {
            if (dialog != null) return;
            String audio = Manifest.permission.RECORD_AUDIO;
            if (ContextCompat.checkSelfPermission(page.requireContext(), audio) == PackageManager.PERMISSION_GRANTED)
                listen();
            else if (page.shouldShowRequestPermissionRationale(audio)) {
                dialog = new AlertDialog.Builder(page.requireContext()).setMessage(R.string.voice_reason)
                        .setNegativeButton(R.string.voice_cancel, null)
                        .setPositiveButton(R.string.voice_allow, (d, i) -> permission.launch(audio)).create();
                dialog.setOnDismissListener(d -> { if (dialog == d) dialog = null; });
                dialog.show();
            } else permission.launch(audio);
        });
        bar.addView(button, index);
    }

    private Intent request() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, page.getString(R.string.voice_prompt));
    }

    private void listen() {
        close();
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(page.requireContext())) {
                fallback();
                return;
            }
            SpeechRecognizer current = SpeechRecognizer.createSpeechRecognizer(page.requireContext());
            recognizer = current;
            DialogVoiceInputBinding panel = DialogVoiceInputBinding.inflate(page.getLayoutInflater());
            current.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { if (recognizer == current) timer.removeCallbacks(unavailable); }
                @Override public void onBeginningOfSpeech() { if (recognizer == current) timer.removeCallbacks(unavailable); }
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onEvent(int type, Bundle b) {}
                @Override public void onPartialResults(Bundle b) {
                    if (current != recognizer || b == null) return;
                    timer.removeCallbacks(unavailable);
                    List<String> values = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (values != null && !values.isEmpty()) panel.transcript.setText(values.get(0));
                }
                @Override public void onResults(Bundle b) {
                    if (current == recognizer)
                        finish(b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                }
                @Override public void onError(int code) {
                    if (current != recognizer) return;
                    close();
                    if (code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        error(R.string.voice_empty);
                    else if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                        error(R.string.voice_denied);
                    else fallback();
                }
            });
            dialog = new Dialog(page.requireContext());
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setContentView(panel.getRoot());
            dialog.setOnCancelListener(d -> close());
            Window window = dialog.getWindow();
            window.setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
            panel.microphone.setBackground(page.shape(page.color(R.color.sb_tint), 100));
            panel.pulse.setBackground(page.shape(page.color(R.color.sb_accent), 100));
            panel.pulse.setAlpha(.16f);
            panel.cancel.setOnClickListener(v -> close());
            panel.finish.setOnClickListener(v -> {
                stopPulse();
                panel.pulse.setAlpha(0f);
                v.setEnabled(false);
                if (recognizer != current) return;
                timer.removeCallbacks(unavailable);
                timer.removeCallbacks(noSpeech);
                timer.postDelayed(noSpeech, 4500);
                try { current.stopListening(); }
                catch (RuntimeException failure) { fallback(); }
            });
            dialog.show();
            int width = page.requireView().getWidth();
            if (width > page.dp(80)) window.setLayout(Math.min(width - page.dp(40), page.dp(380)), -2);
            if (ValueAnimator.areAnimatorsEnabled()) {
                pulse = ValueAnimator.ofFloat(0f, 1f);
                pulse.setDuration(1450);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
                pulse.addUpdateListener(animation -> {
                    float t = (float) animation.getAnimatedValue();
                    panel.pulse.setScaleX(.84f + .44f * t);
                    panel.pulse.setScaleY(.84f + .44f * t);
                    panel.pulse.setAlpha(.32f * (1f - t));
                });
                pulse.start();
            }
            timer.postDelayed(unavailable, 6500);
            timer.postDelayed(noSpeech, 20000);
            current.startListening(request());
        } catch (RuntimeException unavailable) {
            fallback();
        }
    }

    private void fallback() {
        close();
        try { external.launch(request()); }
        catch (RuntimeException unavailable) { error(R.string.voice_missing); }
    }

    private void finish(List<String> results) {
        close();
        String query = results == null || results.isEmpty() || results.get(0) == null
                ? "" : results.get(0).trim().replaceAll("[.!?。]+$", "").trim();
        if (query.isEmpty()) error(R.string.voice_empty);
        else if (deliver != null) deliver.accept(query);
    }

    private void error(int message) {
        if (deliver != null) Toast.makeText(page.requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private void stopPulse() {
        if (pulse != null) pulse.cancel();
        pulse = null;
    }

    private void close() {
        stopPulse();
        timer.removeCallbacks(unavailable);
        timer.removeCallbacks(noSpeech);
        SpeechRecognizer previous = recognizer;
        recognizer = null;
        if (previous != null) previous.destroy();
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    @Override public void onStop(@NonNull LifecycleOwner owner) { close(); }
    @Override public void onDestroy(@NonNull LifecycleOwner owner) {
        deliver = null;
        close();
    }
}
