package dev.jason.gboardpatches.extension.frostedglass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

import androidx.annotation.RequiresApi;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** Lightweight keyboard-root decorations. No work is done while the IME window is hidden. */
public final class GboardLiquidVisualRuntime {
    private static final String ROOT = ".keyboard-base-area.keyboard-outline";
    private static final String FLOATING_ROOT = ".keyboard-base-area";
    private static final String WALLPAPER_FILE = "gboard-patches-keyboard-wallpaper";
    private static final Map<View, WeakReference<Session>> SESSIONS = new WeakHashMap<>();

    private GboardLiquidVisualRuntime() { }

    public static void onShown(Object receiver) {
        try {
            if (!(receiver instanceof Context)) return;
            Context context = (Context) receiver;
            View decor = android.inputmethodservice.InputMethodService.class.isInstance(receiver)
                    ? ((android.inputmethodservice.InputMethodService) receiver).getWindow()
                            .getWindow().getDecorView()
                    : null;
            View root = findRoot(decor);
            if (root == null) return;
            Session session;
            synchronized (SESSIONS) {
                WeakReference<Session> current = SESSIONS.get(root);
                session = current == null ? null : current.get();
                if (session == null) {
                    session = new Session(root);
                    SESSIONS.put(root, new WeakReference<>(session));
                    root.addOnAttachStateChangeListener(session);
                    root.addOnLayoutChangeListener(session);
                }
            }
            session.attached = root.isAttachedToWindow();
            session.visible = true;
            session.installWatchdogs();
            session.configure(context);
        } catch (Throwable ignored) { }
    }

    public static void onHidden(Object receiver) {
        synchronized (SESSIONS) {
            for (WeakReference<Session> reference : SESSIONS.values()) {
                Session session = reference.get();
                if (session != null) session.pause();
            }
        }
    }

    /** Reload the file after it is replaced from the Patches settings screen. */
    public static void reloadWallpaper(Context context) {
        synchronized (SESSIONS) {
            for (WeakReference<Session> reference : SESSIONS.values()) {
                Session session = reference.get();
                if (session == null) continue;
                View root = session.rootRef.get();
                if (root == null) continue;
                if (Looper.myLooper() == Looper.getMainLooper()) session.reloadWallpaper(context);
                else root.post(() -> session.reloadWallpaper(context));
            }
        }
    }

    private static View findRoot(View view) {
        if (view == null) return null;
        Object tag = view.getTag();
        if (ROOT.equals(tag)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findRoot(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        if (FLOATING_ROOT.equals(tag)) return view;
        return null;
    }

    private static final class Session implements View.OnAttachStateChangeListener,
            View.OnLayoutChangeListener, ViewTreeObserver.OnPreDrawListener,
            ViewTreeObserver.OnWindowFocusChangeListener {
        private final WeakReference<View> rootRef;
        private ViewGroup host;
        private WallpaperView wallpaper;
        private RgbBorderOverlayView border;
        private GlassHighlightView highlights;
        private boolean attached;
        private boolean visible;
        private ViewTreeObserver watchedObserver;
        private long wallpaperLength = -1;
        private long wallpaperModified = -1;

        Session(View root) { rootRef = new WeakReference<>(root); }

        void configure(Context context) {
            View root = rootRef.get();
            if (!(root instanceof ViewGroup)) return;
            ViewGroup group = (ViewGroup) root;
            if (host != group) {
                removeLayers();
                host = group;
            }
            File file = new File(context.getFilesDir(), WALLPAPER_FILE);
            if (!file.isFile() || file.length() <= 0) removeWallpaper();
            else if (wallpaper != null && (wallpaperLength != file.length()
                    || wallpaperModified != file.lastModified())) removeWallpaper();
            if (file.isFile() && file.length() > 0 && wallpaper == null) {
                try {
                    WallpaperView image = new WallpaperView(context);
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    Drawable drawable;
                    if (Build.VERSION.SDK_INT >= 28) {
                        drawable = android.graphics.ImageDecoder.decodeDrawable(
                                android.graphics.ImageDecoder.createSource(file),
                                (decoder, info, source) -> decoder.setTargetSize(
                                        Math.max(1, Math.min(2048, root.getWidth())),
                                        Math.max(1, Math.min(2048, root.getHeight()))));
                    } else {
                        drawable = Drawable.createFromPath(file.getAbsolutePath());
                    }
                    if (drawable != null) {
                        image.setImageDrawable(drawable);
                        image.setAlpha(GboardLiquidVisualSettings.wallpaperOpacity(context) / 100f);
                        group.getOverlay().add(image);
                        wallpaper = image;
                        wallpaperLength = file.length();
                        wallpaperModified = file.lastModified();
                        layoutOverlayViews();
                        if (attached) image.startAnimation();
                    }
                } catch (Throwable ignored) { }
            }
            if (attached && wallpaper != null) wallpaper.startAnimation();
            if (GboardLiquidVisualSettings.rgbEnabled(context)) {
                if (border == null) {
                    border = new RgbBorderOverlayView(context, root);
                    border.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    group.addView(border, ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT);
                    layoutOverlayViews();
                }
                border.setAnimatedRgbEnabled(attached && visible);
                border.paint.setAlpha(Math.round(255f * GboardLiquidVisualSettings.rgbOpacity(context) / 100f));
                border.invalidate();
                group.invalidate();
            } else if (border != null) {
                border.setAnimatedRgbEnabled(false);
                group.removeView(border);
                border = null;
            }
            boolean glassEnabled = GboardPatchesSettings.readRuntimeSetting(context,
                    GboardFrostedGlassSettings::readEnabled, false);
            if (glassEnabled && highlights == null) {
                highlights = new GlassHighlightView(context, root);
                group.getOverlay().add(highlights);
                layoutOverlayViews();
            } else if (!glassEnabled && highlights != null) {
                group.getOverlay().remove(highlights);
                highlights = null;
            }
        }

        private void layoutOverlayViews() {
            View root = rootRef.get();
            if (root == null) return;
            int width = root.getWidth();
            int height = root.getHeight();
            if (width <= 0 || height <= 0) return;
            layoutOverlay(wallpaper, width, height);
            layoutOverlay(border, width, height);
            layoutOverlay(highlights, width, height);
        }

        private static void layoutOverlay(View overlay, int width, int height) {
            if (overlay == null) return;
            int widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
            int heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY);
            overlay.measure(widthSpec, heightSpec);
            overlay.layout(0, 0, width, height);
        }

        @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                int oldLeft, int oldTop, int oldRight, int oldBottom) {
            layoutOverlayViews();
        }

        void pause() {
            visible = false;
            attached = false;
            removeWatchdogs();
            if (border != null) border.setAnimatedRgbEnabled(false);
            if (wallpaper != null) wallpaper.stopAnimation();
        }

        void reloadWallpaper(Context context) {
            removeWallpaper();
            configure(context);
        }

        private void removeWallpaper() {
            if (wallpaper == null) return;
            wallpaper.stopAnimation();
            wallpaper.setImageDrawable(null);
            if (host != null) host.getOverlay().remove(wallpaper);
            wallpaper = null;
            wallpaperLength = -1;
            wallpaperModified = -1;
        }

        private void removeLayers() {
            pause();
            removeWallpaper();
            if (host != null) {
                if (border != null) host.removeView(border);
                if (highlights != null) host.getOverlay().remove(highlights);
            }
            border = null;
            highlights = null;
        }

        @Override public void onViewAttachedToWindow(View view) {
            attached = true;
            visible = true;
            installWatchdogs();
            if (border != null) border.setAnimatedRgbEnabled(true);
            if (wallpaper != null) wallpaper.startAnimation();
        }
        @Override public void onViewDetachedFromWindow(View view) {
            removeWatchdogs();
            pause();
        }

        private void installWatchdogs() {
            View root = rootRef.get();
            if (root == null || !root.isAttachedToWindow()) return;
            ViewTreeObserver observer = root.getViewTreeObserver();
            if (!observer.isAlive() || watchedObserver == observer) return;
            removeWatchdogs();
            observer.addOnPreDrawListener(this);
            observer.addOnWindowFocusChangeListener(this);
            watchedObserver = observer;
        }

        private void removeWatchdogs() {
            ViewTreeObserver observer = watchedObserver;
            watchedObserver = null;
            if (observer == null || !observer.isAlive()) return;
            observer.removeOnPreDrawListener(this);
            observer.removeOnWindowFocusChangeListener(this);
        }

        private boolean keyboardVisible() {
            View root = rootRef.get();
            return attached && visible && root != null && root.isShown()
                    && root.getWindowVisibility() == View.VISIBLE;
        }

        private void restartWallpaperIfNeeded() {
            if (!keyboardVisible() || wallpaper == null || Build.VERSION.SDK_INT < 28) return;
            Drawable drawable = wallpaper.getDrawable();
            if (drawable instanceof AnimatedImageDrawable) {
                AnimatedImageDrawable animated = (AnimatedImageDrawable) drawable;
                if (!animated.isRunning()) {
                    animated.start();
                    wallpaper.invalidate();
                }
            }
        }

        @Override public boolean onPreDraw() {
            restartWallpaperIfNeeded();
            return true;
        }

        @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
            if (hasWindowFocus) restartWallpaperIfNeeded();
        }
    }

    @RequiresApi(28)
    private static void startIfAnimated(Drawable drawable) {
        if (drawable instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) drawable).start();
    }

    @RequiresApi(28)
    private static void stopIfAnimated(Drawable drawable) {
        if (drawable instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) drawable).stop();
    }

    /** ImageView supplies the Drawable.Callback needed for AnimatedImageDrawable frame scheduling. */
    private static final class WallpaperView extends ImageView {
        WallpaperView(Context context) { super(context); }

        void startAnimation() {
            if (!isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
            if (Build.VERSION.SDK_INT >= 28) startIfAnimated(getDrawable());
        }

        void stopAnimation() {
            if (Build.VERSION.SDK_INT >= 28) stopIfAnimated(getDrawable());
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            startAnimation();
        }

        @Override protected void onDetachedFromWindow() {
            stopAnimation();
            super.onDetachedFromWindow();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) startAnimation();
            else stopAnimation();
        }

        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility == VISIBLE) startAnimation();
            else stopAnimation();
        }

        @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
            super.onWindowFocusChanged(hasWindowFocus);
            if (hasWindowFocus) startAnimation();
        }

        @Override public void onVisibilityAggregated(boolean isVisible) {
            super.onVisibilityAggregated(isVisible);
            if (isVisible) startAnimation();
            else stopAnimation();
        }
    }

    /** Static one-dp specular edges for the keyboard surface and Gboard SoftKeyView keycaps. */
    private static final class GlassHighlightView extends View {
        private final WeakReference<View> source;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect keyBounds = new Rect();
        private final float radius;
        GlassHighlightView(Context context, View root) {
            super(context);
            source = new WeakReference<>(root);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(getResources().getDisplayMetrics().density);
            paint.setColor(0x42FFFFFF);
            radius = 4f * getResources().getDisplayMetrics().density;
            if (Build.VERSION.SDK_INT >= 21) {
                setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, android.graphics.Outline outline) {
                        View sourceView = GlassHighlightView.this.source.get();
                        if (sourceView != null && sourceView.getOutlineProvider() != null)
                            sourceView.getOutlineProvider().getOutline(sourceView, outline);
                        else outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 0f);
                    }
                });
                setClipToOutline(true);
            }
        }
        @Override protected void onDraw(Canvas canvas) {
            View root = source.get();
            if (root == null) return;
            float inset = paint.getStrokeWidth() / 2f;
            canvas.drawRoundRect(inset, inset, getWidth() - inset, getHeight() - inset,
                    radius, radius, paint);
            drawKeyEdges(canvas, root, root);
        }
        private void drawKeyEdges(Canvas canvas, View root, View node) {
            if (node != root && node.getClass().getName().contains("SoftKeyView")
                    && node.getVisibility() == VISIBLE && node.getWidth() > 0 && node.getHeight() > 0) {
                keyBounds.set(0, 0, node.getWidth(), node.getHeight());
                ((ViewGroup) root).offsetDescendantRectToMyCoords(node, keyBounds);
                float inset = paint.getStrokeWidth() / 2f;
                canvas.drawRoundRect(keyBounds.left + inset, keyBounds.top + inset,
                        keyBounds.right - inset, keyBounds.bottom - inset,
                        radius, radius, paint);
            }
            if (node instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) node;
                for (int index = 0; index < group.getChildCount(); index++)
                    drawKeyEdges(canvas, root, group.getChildAt(index));
            }
        }
    }

    private static final class RgbBorderOverlayView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF bounds = new RectF();
        private final WeakReference<View> source;
        private boolean animatedRgbEnabled;
        private long animationStart;
        private int shaderWidth;
        private int shaderHeight;
        private int shapeWidth;
        private int shapeHeight;
        private GboardFrostedGlassShape shape;
        RgbBorderOverlayView(Context context, View root) {
            super(context);
            source = new WeakReference<>(root);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.5f * getResources().getDisplayMetrics().density);
        }

        void setAnimatedRgbEnabled(boolean enabled) {
            if (animatedRgbEnabled == enabled) return;
            animatedRgbEnabled = enabled;
            if (enabled) animationStart = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            View root = source.get();
            if (root == null || getWidth() <= 0 || getHeight() <= 0) return;
            bounds.set(paint.getStrokeWidth() / 2, paint.getStrokeWidth() / 2,
                    getWidth() - paint.getStrokeWidth() / 2,
                    getHeight() - paint.getStrokeWidth() / 2);
            if (shapeWidth != getWidth() || shapeHeight != getHeight() || shape == null) {
                shape = GboardFrostedGlassShape.resolve(root, root.getBackground());
                shapeWidth = getWidth();
                shapeHeight = getHeight();
            }
            path.reset();
            if (shape != null) path.set(shape.path(0f, 0f));
            else path.addRoundRect(bounds, 0f, 0f, Path.Direction.CW);
            ensureShader(getWidth(), getHeight());
            canvas.save();
            canvas.clipPath(path);
            float rotation = ((SystemClock.uptimeMillis() - animationStart) % 4200L)
                    * 360f / 4200f;
            canvas.rotate(rotation, getWidth() / 2f, getHeight() / 2f);
            canvas.drawPath(path, paint);
            canvas.restore();
            if (animatedRgbEnabled && isShown()) postInvalidateOnAnimation();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            shapeWidth = 0;
            shapeHeight = 0;
            path.reset();
            ensureShader(width, height);
            invalidate();
        }

        private void ensureShader(int width, int height) {
            if (width <= 0 || height <= 0 || shaderWidth == width && shaderHeight == height) return;
            int[] colors = {Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
                    Color.BLUE, Color.MAGENTA, Color.RED};
            paint.setShader(new SweepGradient(width / 2f, height / 2f, colors, null));
            shaderWidth = width;
            shaderHeight = height;
        }
    }
}
