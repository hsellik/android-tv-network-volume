package com.hendrig.networkvolume;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Host process for the controllers. An accessibility service is the only app component Android
 * keeps alive across TV usage without a visible notification. It reads no screen content and
 * filters keys only while the receiver menu is open (the D-pad and Back keys that drive it). The
 * menu opens on a quick double press of Mute, which the app sees as two mute changes; it never
 * sees the volume keys themselves and follows the TV's volume counter instead.
 */
public class NetworkVolumeAccessibilityService extends AccessibilityService {
    // Hidden AudioManager broadcast constants; both actions are protected system broadcasts,
    // so registering without an export flag is allowed on every Android version.
    private static final String VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION";
    private static final String STREAM_MUTE_CHANGED_ACTION = "android.media.STREAM_MUTE_CHANGED_ACTION";
    private static final String EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE";
    private static final String EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE";
    private static final String EXTRA_PREV_VOLUME_STREAM_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE";
    private static final String EXTRA_STREAM_VOLUME_MUTED = "android.media.EXTRA_STREAM_VOLUME_MUTED";

    private final BroadcastReceiver counterChangedBroadcastReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1) != AudioManager.STREAM_MUSIC) return;
            int newCounter = intent.getIntExtra(EXTRA_VOLUME_STREAM_VALUE, -1);
            int previousCounter = intent.getIntExtra(EXTRA_PREV_VOLUME_STREAM_VALUE, -1);
            if (newCounter >= 0 && previousCounter >= 0 && newCounter != previousCounter) onVolumeKeyActivity();
            if (newCounter >= 0 && previousCounter >= 0) volumeController.onTvCounterChanged(previousCounter, newCounter);
        }
    };

    private final BroadcastReceiver streamMuteChangedBroadcastReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1) != AudioManager.STREAM_MUSIC) return;
            boolean isTvStreamMuted = intent.getBooleanExtra(EXTRA_STREAM_VOLUME_MUTED, false);
            Log.d(Logging.TAG, "tv mute " + isTvStreamMuted);
            volumeController.onTvStreamMuteChanged(isTvStreamMuted);
            onMuteKeyPressed();
        }
    };

    // The menu trigger. The remote's Mute key is the one key whose presses the app can see without
    // filtering keys: every press flips the TV's mute state, and the TV announces each flip. Two
    // flips this close together are a double press.
    private static final long DOUBLE_PRESS_WINDOW_MS = 400;
    private long lastMuteChangeAtMs = Long.MIN_VALUE / 2;

    // Debug builds only: `adb shell am broadcast -a com.hendrig.networkvolume.DEBUG_KEY --ei keycode 20` feeds a
    // key press (here D-pad down) to the open menu as if it came from the remote. Needed because
    // `adb shell input keyevent` injects below the accessibility key filter, so injected keys never reach onKeyEvent.
    private static final String DEBUG_KEY_ACTION = "com.hendrig.networkvolume.DEBUG_KEY";
    private final BroadcastReceiver debugKeyBroadcastReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int keyCode = intent.getIntExtra("keycode", -1);
            if (keyCode < 0 || !isRunning) return;
            onKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
            onKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        }
    };

    // Key filtering and volume holds do not mix: while any accessibility service filters keys,
    // Android's TV key policy consumes each volume key-down before the input dispatcher sees it,
    // so the dispatcher never starts auto-repeat and a hold moves one step (measured 2026-12-08
    // with the real remote; see README). The filter is therefore on only while the menu is open,
    // and a volume key closes the menu.
    private boolean isKeyFilterEnabled;

    private ReceiverVolumeController volumeController;
    private ReceiverMenuController menuController;
    private YamahaEventListener receiverEventListener;
    private ReceiverLevelOverlay levelOverlay;
    private ReceiverMenuOverlay menuOverlay;
    private boolean isRunning;

    @Override protected void onServiceConnected() {
        YamahaReceiverClient receiverClient = new YamahaReceiverClient(() -> NetworkVolumePreferences.readReceiverIp(this));
        levelOverlay = new ReceiverLevelOverlay(this);
        volumeController = new ReceiverVolumeController(
                new TvVolumeCounter((AudioManager) getSystemService(Context.AUDIO_SERVICE)), receiverClient, levelOverlay);
        menuOverlay = new ReceiverMenuOverlay(this);
        menuController = new ReceiverMenuController(menuOverlay, receiverClient, this::onMenuOpenChanged,
                getString(R.string.menu_value_pending), getString(R.string.menu_value_on),
                getString(R.string.menu_value_off), getString(R.string.menu_value_standby));
        receiverEventListener = new YamahaEventListener(receiverClient, event -> {
            volumeController.onReceiverEvent(event);
            menuController.onReceiverEvent(event);
        });
        receiverEventListener.startListening();
        menuController.loadCapabilities();
        registerReceiver(counterChangedBroadcastReceiver, new IntentFilter(VOLUME_CHANGED_ACTION));
        registerReceiver(streamMuteChangedBroadcastReceiver, new IntentFilter(STREAM_MUTE_CHANGED_ACTION));
        volumeController.fetchInitialReceiverStatus();
        isRunning = true;
        AccessibilityServiceInfo serviceInfo = getServiceInfo();
        isKeyFilterEnabled = serviceInfo != null && (serviceInfo.flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0;
        setKeyFilterEnabled(false);
        if (BuildConfig.DEBUG) registerReceiver(debugKeyBroadcastReceiver, new IntentFilter(DEBUG_KEY_ACTION), Context.RECEIVER_EXPORTED);
    }

    @Override public boolean onUnbind(Intent intent) {
        releaseResources();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        releaseResources();
        super.onDestroy();
    }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        return isRunning && menuController.onKeyEvent(event);
    }

    /** A volume key is in use: the menu closes, which also stops filtering keys. */
    private void onVolumeKeyActivity() {
        if (menuController.isMenuOpen()) menuController.closeMenu();
    }

    private void onMuteKeyPressed() {
        long nowMs = SystemClock.elapsedRealtime();
        boolean isDoublePress = nowMs - lastMuteChangeAtMs <= DOUBLE_PRESS_WINDOW_MS;
        lastMuteChangeAtMs = isDoublePress ? Long.MIN_VALUE / 2 : nowMs; // a third press starts over
        if (isDoublePress) {
            Log.d(Logging.TAG, "mute double press");
            menuController.toggleMenu();
        }
    }

    private void onMenuOpenChanged(boolean isMenuOpen) {
        levelOverlay.setSuppressed(isMenuOpen);
        setKeyFilterEnabled(isMenuOpen);
    }

    private void setKeyFilterEnabled(boolean isEnabled) {
        if (isEnabled == isKeyFilterEnabled) return;
        AccessibilityServiceInfo serviceInfo = getServiceInfo();
        if (serviceInfo == null) return;
        if (isEnabled) serviceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        else serviceInfo.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(serviceInfo);
        isKeyFilterEnabled = isEnabled;
        Log.d(Logging.TAG, isEnabled ? "filter on" : "filter off");
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    private void releaseResources() {
        if (!isRunning) return;
        isRunning = false;
        if (BuildConfig.DEBUG) unregisterReceiver(debugKeyBroadcastReceiver);
        unregisterReceiver(counterChangedBroadcastReceiver);
        unregisterReceiver(streamMuteChangedBroadcastReceiver);
        receiverEventListener.stopListening();
        volumeController.stopPendingWork();
        menuController.stopPendingWork();
        menuOverlay.detachNow();
        levelOverlay.detachNow();
    }
}
