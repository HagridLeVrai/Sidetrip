package io.github.hagridlevrai.sidetrip.probe;

import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.List;

/** Passes everything on to the window's own callback. */
class WindowCallbackWrapper implements Window.Callback {
    private final Window.Callback inner;

    WindowCallbackWrapper(Window.Callback inner) {
        this.inner = inner;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return inner.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchKeyShortcutEvent(KeyEvent event) {
        return inner.dispatchKeyShortcutEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        return inner.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchTrackballEvent(MotionEvent event) {
        return inner.dispatchTrackballEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return inner.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
        return inner.dispatchPopulateAccessibilityEvent(event);
    }

    @Override
    public View onCreatePanelView(int feature) {
        return inner.onCreatePanelView(feature);
    }

    @Override
    public boolean onCreatePanelMenu(int feature, Menu menu) {
        return inner.onCreatePanelMenu(feature, menu);
    }

    @Override
    public boolean onPreparePanel(int feature, View view, Menu menu) {
        return inner.onPreparePanel(feature, view, menu);
    }

    @Override
    public boolean onMenuOpened(int feature, Menu menu) {
        return inner.onMenuOpened(feature, menu);
    }

    @Override
    public boolean onMenuItemSelected(int feature, MenuItem item) {
        return inner.onMenuItemSelected(feature, item);
    }

    @Override
    public void onWindowAttributesChanged(WindowManager.LayoutParams attributes) {
        inner.onWindowAttributesChanged(attributes);
    }

    @Override
    public void onContentChanged() {
        inner.onContentChanged();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        inner.onWindowFocusChanged(hasFocus);
    }

    @Override
    public void onAttachedToWindow() {
        inner.onAttachedToWindow();
    }

    @Override
    public void onDetachedFromWindow() {
        inner.onDetachedFromWindow();
    }

    @Override
    public void onPanelClosed(int feature, Menu menu) {
        inner.onPanelClosed(feature, menu);
    }

    @Override
    public boolean onSearchRequested() {
        return inner.onSearchRequested();
    }

    @Override
    public boolean onSearchRequested(SearchEvent event) {
        return inner.onSearchRequested(event);
    }

    @Override
    public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
        return inner.onWindowStartingActionMode(callback);
    }

    @Override
    public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
        return inner.onWindowStartingActionMode(callback, type);
    }

    @Override
    public void onActionModeStarted(ActionMode mode) {
        inner.onActionModeStarted(mode);
    }

    @Override
    public void onActionModeFinished(ActionMode mode) {
        inner.onActionModeFinished(mode);
    }

    @Override
    public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> data, Menu menu, int deviceId) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) inner.onProvideKeyboardShortcuts(data, menu, deviceId);
    }

    @Override
    public void onPointerCaptureChanged(boolean hasCapture) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) inner.onPointerCaptureChanged(hasCapture);
    }
}
