package com.example.shareboxapp.ui.components;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.example.shareboxapp.R;
import com.example.shareboxapp.ui.Page;

public final class FloatingAiBotHelper {
    private static final String[] PROMPTS = {
            "Cần thuê hay mượn đồ gì? Hỏi tôi nhé!",
            "Tìm máy ảnh, lens chụp cuối tuần?",
            "Cần đồ cắm trại hay dụng cụ sửa nhà?",
            "Muốn tìm đồ cho thuê miễn phí gần bạn?"
    };

    private static final long DROP_SHOW_DELAY_MS = 1500L;
    private static final long ROTATE_INTERVAL_MS = 5000L;
    private static final long IDLE_SLEEP_DELAY_MS = 16000L;

    // Lưu trạng thái tắt theo phiên chạy trong RAM; chỉ reset khi tắt hẳn và mở lại ứng dụng
    private static boolean dismissedThisSession = false;

    private final Context ctx;
    private final Bundle memory;
    private final Runnable onOpenAi;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Runnable bubbleTicker;
    private Runnable showAfterDropTask;
    private Runnable expressionTicker;
    private Runnable sleepTask;
    private Runnable resetFaceTask;
    private AnimatorSet haloAnimator;
    private View botView;
    private View bubbleView;
    private ImageView botIconView;

    private boolean isSleeping = false;
    private boolean isDragging = false;
    private boolean isShowingSpecialFace = false;
    private int expressionCycle = 0;

    public FloatingAiBotHelper(Context ctx, Page ignored, Bundle memory, Runnable onOpenAi) {
        this.ctx = ctx;
        this.memory = memory;
        this.onOpenAi = onOpenAi;
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    private TextView label(String content, float sp, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(content);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.sb_ink));
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private ViewGroup resolveOverlayHost(View fallbackRoot) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                View content = ((Activity) c).findViewById(android.R.id.content);
                if (content instanceof ViewGroup) return (ViewGroup) content;
                break;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return fallbackRoot instanceof ViewGroup ? (ViewGroup) fallbackRoot : null;
    }

    private void setFace(int drawableRes) {
        if (botIconView != null) {
            botIconView.setImageResource(drawableRes);
        }
    }

    private void showTemporaryFace(int drawableRes, long durationMs) {
        if (botIconView == null) return;
        isSleeping = false;
        isShowingSpecialFace = true;
        if (resetFaceTask != null) {
            handler.removeCallbacks(resetFaceTask);
            resetFaceTask = null;
        }
        setFace(drawableRes);
        if (durationMs > 0) {
            resetFaceTask = () -> {
                isShowingSpecialFace = false;
                if (botIconView != null && !isSleeping && !isDragging) {
                    setFace(R.drawable.sb_ic_ai_bot);
                }
            };
            handler.postDelayed(resetFaceTask, durationMs);
        }
    }

    private void resetSleepTimer() {
        if (sleepTask != null) {
            handler.removeCallbacks(sleepTask);
            sleepTask = null;
        }
        if (dismissedThisSession || botView == null) return;
        sleepTask = () -> {
            if (botView != null && !dismissedThisSession && !isDragging) {
                isSleeping = true;
                isShowingSpecialFace = false;
                setFace(R.drawable.sb_ic_ai_bot_sleepy);
            }
        };
        handler.postDelayed(sleepTask, IDLE_SLEEP_DELAY_MS);
    }

    @SuppressLint("ClickableViewAccessibility")
    public void attach(View root) {
        detach();
        if (dismissedThisSession) return;

        ViewGroup host = resolveOverlayHost(root);
        if (host == null) return;
        host.setClipChildren(false);
        host.setClipToPadding(false);

        int boxSize = dp(72);
        int iconSize = dp(52);

        FrameLayout botContainer = new FrameLayout(ctx);
        botContainer.setClipChildren(false);
        botContainer.setClipToPadding(false);
        botContainer.setElevation(dp(12));
        botContainer.setVisibility(View.INVISIBLE);

        // Vòng hào quang đồng tâm phía sau robot
        View haloView = new View(ctx);
        GradientDrawable haloBg = new GradientDrawable();
        haloBg.setShape(GradientDrawable.OVAL);
        haloBg.setColor(0x403B82F6);
        haloBg.setStroke(dp(2), 0x995EEAD4);
        haloView.setBackground(haloBg);
        botContainer.addView(haloView, new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));

        // Icon chú robot AI
        ImageView botIcon = new ImageView(ctx);
        botIcon.setImageResource(R.drawable.sb_ic_ai_bot);
        botIcon.setContentDescription(ctx.getString(R.string.sb_open_ai));
        botIcon.setElevation(dp(4));
        botContainer.addView(botIcon, new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        botIconView = botIcon;

        // Nút X trắng tròn nhỏ ở góc trên bên phải
        TextView closeBtn = label("✕", 10, true);
        closeBtn.setGravity(Gravity.CENTER);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setColor(0xffffffff);
        closeBg.setCornerRadius(dp(100));
        closeBg.setStroke(dp(1), 0x260f172a);
        closeBtn.setBackground(closeBg);
        closeBtn.setElevation(dp(14));
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.END);
        closeLp.setMargins(0, dp(3), dp(3), 0);
        botContainer.addView(closeBtn, closeLp);

        // Bong bóng câu gợi ý
        TextView speechBubble = label(PROMPTS[0], 13, false);
        speechBubble.setLineSpacing(dp(2), 1.05f);
        speechBubble.setPadding(dp(13), dp(9), dp(13), dp(9));
        speechBubble.setElevation(dp(10));
        speechBubble.setVisibility(View.INVISIBLE);
        speechBubble.setOnClickListener(v -> onOpenAi.run());

        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(boxSize, boxSize, Gravity.TOP | Gravity.START);
        host.addView(botContainer, botLp);
        botView = botContainer;

        FrameLayout.LayoutParams bubbleLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        host.addView(speechBubble, bubbleLp);
        bubbleView = speechBubble;

        final int[] promptIndex = {0};

        // Đặt câu thoại sang trái hoặc phải robot và căn chuẩn theo chiều cao thật sau khi layout xong
        Runnable showBubbleAligned = () -> {
            if (botView == null || bubbleView == null || dismissedThisSession || isDragging) return;
            int screenW = host.getWidth();
            int screenH = host.getHeight();
            if (screenW <= 0 || screenH <= 0) return;

            int bx = botLp.leftMargin;
            int by = botLp.topMargin;
            int spaceLeft = bx - dp(10);
            int spaceRight = screenW - (bx + boxSize) - dp(10);
            boolean placeLeft = spaceLeft > spaceRight;

            int availableW = Math.max(dp(135), Math.min(dp(210), placeLeft ? spaceLeft : spaceRight));
            speechBubble.setMaxWidth(availableW);
            speechBubble.setText(PROMPTS[promptIndex[0]]);

            float r = dp(16), tail = dp(4);
            GradientDrawable bubbleBg = new GradientDrawable();
            bubbleBg.setColor(0xffffffff);
            bubbleBg.setStroke(dp(1), 0x1a0f172a);
            bubbleBg.setCornerRadii(placeLeft
                    ? new float[]{r, r, r, r, tail, tail, r, r}
                    : new float[]{r, r, r, r, r, r, tail, tail});
            speechBubble.setBackground(bubbleBg);

            speechBubble.setAlpha(0f);
            speechBubble.setVisibility(View.INVISIBLE);
            speechBubble.requestLayout();

            speechBubble.post(() -> {
                if (botView == null || bubbleView == null || dismissedThisSession || isDragging) return;
                int bw = speechBubble.getWidth();
                int bh = speechBubble.getHeight();

                int targetX = placeLeft ? (bx - bw - dp(6)) : (bx + boxSize + dp(6));
                int targetY = by + (boxSize - bh) / 2;

                targetX = Math.max(dp(6), Math.min(screenW - bw - dp(6), targetX));
                targetY = Math.max(dp(8), Math.min(screenH - bh - dp(8), targetY));

                bubbleLp.leftMargin = targetX;
                bubbleLp.topMargin = targetY;
                speechBubble.setLayoutParams(bubbleLp);
                speechBubble.setVisibility(View.VISIBLE);
                speechBubble.animate().alpha(1f).setDuration(200).start();

                // Nở nụ cười rạng rỡ khi câu gợi ý bật lên
                showTemporaryFace(R.drawable.sb_ic_ai_bot_happy, 1200L);
            });
        };

        Runnable scheduleBubbleAfterDelay = () -> {
            if (showAfterDropTask != null) {
                handler.removeCallbacks(showAfterDropTask);
                showAfterDropTask = null;
            }
            if (dismissedThisSession) return;
            showAfterDropTask = () -> {
                if (!isDragging && !dismissedThisSession) {
                    showBubbleAligned.run();
                }
            };
            handler.postDelayed(showAfterDropTask, DROP_SHOW_DELAY_MS);
        };

        startHalo(haloView);
        startExpressions();
        resetSleepTimer();

        int touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        botContainer.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startLeft, startTop;

            @Override public boolean onTouch(View v, MotionEvent event) {
                ViewParent parent = v.getParent();
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startLeft = botLp.leftMargin;
                        startTop = botLp.topMargin;
                        isDragging = false;
                        // Đánh thức robot nếu đang buồn ngủ
                        if (isSleeping) {
                            showTemporaryFace(R.drawable.sb_ic_ai_bot_happy, 800L);
                        }
                        resetSleepTimer();
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - downRawX);
                        int dy = Math.round(event.getRawY() - downRawY);
                        if (!isDragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            isDragging = true;
                            if (showAfterDropTask != null) {
                                handler.removeCallbacks(showAfterDropTask);
                                showAfterDropTask = null;
                            }
                            speechBubble.animate().cancel();
                            speechBubble.setVisibility(View.GONE);
                            // Đổi sang mặt ngạc nhiên mắt tròn suốt lúc kéo
                            showTemporaryFace(R.drawable.sb_ic_ai_bot_drag, 0L);
                        }
                        if (isDragging) {
                            int maxX = Math.max(0, host.getWidth() - boxSize);
                            int maxY = Math.max(0, host.getHeight() - boxSize);
                            botLp.leftMargin = Math.max(0, Math.min(maxX, startLeft + dx));
                            botLp.topMargin = Math.max(0, Math.min(maxY, startTop + dy));
                            botContainer.setLayoutParams(botLp);
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
                        resetSleepTimer();
                        if (isDragging) {
                            isDragging = false;
                            memory.putInt("ai_bot_x", botLp.leftMargin);
                            memory.putInt("ai_bot_y", botLp.topMargin);
                            // Khi thả tay ra: nháy mắt tinh nghịch rồi trở lại bình thường
                            showTemporaryFace(R.drawable.sb_ic_ai_bot_wink, 650L);
                            scheduleBubbleAfterDelay.run();
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            onOpenAi.run();
                        }
                        return true;
                }
                return false;
            }
        });

        // Bấm X: tắt luôn trong suốt phiên mở app hiện tại
        closeBtn.setOnClickListener(v -> {
            dismissedThisSession = true;
            detach();
        });

        botContainer.post(() -> {
            if (botView == null || dismissedThisSession) return;
            int maxX = Math.max(0, host.getWidth() - boxSize);
            int maxY = Math.max(0, host.getHeight() - boxSize);

            int initialX = memory.containsKey("ai_bot_x") ? memory.getInt("ai_bot_x") : dp(12);
            int initialY = memory.containsKey("ai_bot_y") ? memory.getInt("ai_bot_y") : Math.max(0, maxY - dp(84));

            botLp.leftMargin = Math.max(0, Math.min(maxX, initialX));
            botLp.topMargin = Math.max(0, Math.min(maxY, initialY));
            botContainer.setLayoutParams(botLp);

            // Chỉ hiện bot sau khi đã nằm đúng vị trí cuối cùng để không nháy ở góc (0, 0)
            botContainer.setAlpha(0f);
            botContainer.setVisibility(View.VISIBLE);
            botContainer.animate().alpha(1f).setDuration(180).start();

            showBubbleAligned.run();
        });

        bubbleTicker = new Runnable() {
            @Override public void run() {
                if (botView == null || dismissedThisSession) return;
                if (!isDragging && speechBubble.getVisibility() == View.VISIBLE) {
                    promptIndex[0] = (promptIndex[0] + 1) % PROMPTS.length;
                    speechBubble.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                        if (botView == null || isDragging || dismissedThisSession) return;
                        showBubbleAligned.run();
                    }).start();
                }
                handler.postDelayed(this, ROTATE_INTERVAL_MS);
            }
        };
        handler.postDelayed(bubbleTicker, ROTATE_INTERVAL_MS);
    }

    private void startHalo(View haloView) {
        ObjectAnimator sx = ObjectAnimator.ofFloat(haloView, View.SCALE_X, 0.92f, 1.45f);
        sx.setRepeatCount(ValueAnimator.INFINITE);
        sx.setRepeatMode(ValueAnimator.RESTART);
        ObjectAnimator sy = ObjectAnimator.ofFloat(haloView, View.SCALE_Y, 0.92f, 1.45f);
        sy.setRepeatCount(ValueAnimator.INFINITE);
        sy.setRepeatMode(ValueAnimator.RESTART);
        ObjectAnimator alpha = ObjectAnimator.ofFloat(haloView, View.ALPHA, 0.75f, 0f);
        alpha.setRepeatCount(ValueAnimator.INFINITE);
        alpha.setRepeatMode(ValueAnimator.RESTART);

        haloAnimator = new AnimatorSet();
        haloAnimator.playTogether(sx, sy, alpha);
        haloAnimator.setDuration(1800L);
        haloAnimator.setInterpolator(new DecelerateInterpolator());
        haloAnimator.start();
    }

    /** Chớp mắt tự nhiên; tự động nhường quyền khi bot đang ngủ, đang kéo hoặc đang cười/nháy mắt. */
    private void startExpressions() {
        expressionTicker = new Runnable() {
            @Override public void run() {
                if (botView == null || dismissedThisSession) return;
                if (!isSleeping && !isDragging && !isShowingSpecialFace) {
                    expressionCycle++;
                    if (expressionCycle % 4 == 0) {
                        // Mỗi nhịp thứ 4: nháy một mắt tinh nghịch
                        showTemporaryFace(R.drawable.sb_ic_ai_bot_wink, 500L);
                    } else {
                        // Chớp mắt đơn tự nhiên, gọn gàng
                        setFace(R.drawable.sb_ic_ai_bot_blink);
                        handler.postDelayed(() -> {
                            if (botView != null && !isSleeping && !isDragging && !isShowingSpecialFace) {
                                setFace(R.drawable.sb_ic_ai_bot);
                            }
                        }, 130L);
                    }
                }
                handler.postDelayed(this, 4200L);
            }
        };
        handler.postDelayed(expressionTicker, 2400L);
    }

    public void detach() {
        if (haloAnimator != null) {
            haloAnimator.cancel();
            haloAnimator = null;
        }
        if (expressionTicker != null) {
            handler.removeCallbacks(expressionTicker);
            expressionTicker = null;
        }
        if (bubbleTicker != null) {
            handler.removeCallbacks(bubbleTicker);
            bubbleTicker = null;
        }
        if (showAfterDropTask != null) {
            handler.removeCallbacks(showAfterDropTask);
            showAfterDropTask = null;
        }
        if (sleepTask != null) {
            handler.removeCallbacks(sleepTask);
            sleepTask = null;
        }
        if (resetFaceTask != null) {
            handler.removeCallbacks(resetFaceTask);
            resetFaceTask = null;
        }
        if (botView != null && botView.getParent() instanceof ViewGroup) {
            ((ViewGroup) botView.getParent()).removeView(botView);
        }
        if (bubbleView != null && bubbleView.getParent() instanceof ViewGroup) {
            ((ViewGroup) bubbleView.getParent()).removeView(bubbleView);
        }
        botView = null;
        bubbleView = null;
        botIconView = null;
        isSleeping = false;
        isDragging = false;
        isShowingSpecialFace = false;
    }
}