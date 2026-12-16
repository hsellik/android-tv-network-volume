package com.hendrig.networkvolume;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The receiver menu: opens and closes the card, moves the selection with the D-pad, sends the
 * chosen change to the receiver and shows what the receiver confirms. The accessibility service
 * opens it (on a Mute double press) and feeds it key events, which only arrive while the menu is
 * open; it consumes the navigation keys and nothing else. All methods run on the main thread.
 */
final class ReceiverMenuController {
    private static final long IDLE_HIDE_DELAY_MS = 6000;
    private static final long READ_BACK_DELAY_MS = 250;   // the receiver reports the new state within ~50 ms
    private static final long BASS_ECHO_WINDOW_MS = 1000;  // bass reports this soon after our own step may be older steps landing
    private static final int BASS_UNITS_PER_STEP = 2;      // the receiver counts 0.5 dB units; the menu moves in whole dB
    private static final int ROW_COUNT = ReceiverMenuOverlay.ROW_COUNT;

    private final ReceiverMenuOverlay menuOverlay;
    private final YamahaReceiverClient receiverClient;
    private final Consumer<Boolean> menuOpenListener;
    private final Handler mainThreadHandler = new Handler(Looper.getMainLooper());
    private final Runnable idleHideTask = this::close;
    private final Runnable readBackTask = this::readBackStatus;
    private final String pendingText;
    private final String onText;
    private final String offText;
    private final String standbyText;

    private ReceiverCapabilities capabilities = ReceiverCapabilities.builtIn();
    private ReceiverStatus lastStatus;
    private int selectedRowIndex;
    private int pendingRowIndex = -1;
    private int requestGeneration; // bumps on every send so stale read-backs are dropped
    private long lastBassSendAtMs = -BASS_ECHO_WINDOW_MS;

    ReceiverMenuController(ReceiverMenuOverlay menuOverlay, YamahaReceiverClient receiverClient,
                           Consumer<Boolean> menuOpenListener, String pendingText, String onText, String offText, String standbyText) {
        this.menuOverlay = menuOverlay;
        this.receiverClient = receiverClient;
        this.menuOpenListener = menuOpenListener;
        this.pendingText = pendingText;
        this.onText = onText;
        this.offText = offText;
        this.standbyText = standbyText;
    }

    void loadCapabilities() {
        receiverClient.fetchCapabilities(fetchedCapabilities -> {
            capabilities = fetchedCapabilities;
            Log.i(Logging.TAG, "Menu options: " + capabilities.soundPrograms.size() + " sound programs, " + capabilities.inputs.size() + " inputs");
            renderRows();
        });
    }

    void stopPendingWork() {
        mainThreadHandler.removeCallbacks(idleHideTask);
        mainThreadHandler.removeCallbacks(readBackTask);
    }

    /** Returns true when the key was consumed. */
    boolean onKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN) Log.d(Logging.TAG, "menu key " + KeyEvent.keyCodeToString(keyCode) + (menuOverlay.isShowing() ? " (open)" : " (closed)"));
        boolean isKeyUp = event.getAction() == KeyEvent.ACTION_UP;
        // Bass is a slider, so holding Left/Right keeps stepping it; the other rows act once per press.
        boolean isStepKeyDown = event.getAction() == KeyEvent.ACTION_DOWN
                && (event.getRepeatCount() == 0 || selectedRowIndex == ReceiverMenuOverlay.ROW_BASS);
        if (!menuOverlay.isShowing()) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (isKeyUp) close();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveSelection(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveSelection(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (isStepKeyDown) activateSelectedRow(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (isStepKeyDown) activateSelectedRow(1);
                return true;
            default:
                return false;
        }
    }

    /** A change reported by the receiver itself (its remote, the app, or our own command landing). */
    void onReceiverEvent(ReceiverEvent event) {
        if (lastStatus == null) return;
        boolean isBassEcho = SystemClock.elapsedRealtime() - lastBassSendAtMs < BASS_ECHO_WINDOW_MS;
        lastStatus = new ReceiverStatus(
                event.volumeUnits != null ? event.volumeUnits : lastStatus.volumeUnits,
                event.isMuted != null ? event.isMuted : lastStatus.isMuted,
                event.isPoweredOn != null ? event.isPoweredOn : lastStatus.isPoweredOn,
                event.inputId != null ? event.inputId : lastStatus.inputId,
                event.soundProgramId != null ? event.soundProgramId : lastStatus.soundProgramId,
                event.isExtraBassOn != null ? event.isExtraBassOn : lastStatus.isExtraBassOn,
                event.isEnhancerOn != null ? event.isEnhancerOn : lastStatus.isEnhancerOn,
                event.bassUnits != null && !isBassEcho ? event.bassUnits : lastStatus.bassUnits);
        if (pendingRowIndex >= 0 && event.isPoweredOn == null) return; // our own change; the read-back clears the pending mark
        if (event.isStatusUpdated && menuOverlay.isShowing()) {
            // A change the event does not detail (e.g. tone control from the receiver's remote): fetch it.
            mainThreadHandler.removeCallbacks(readBackTask);
            mainThreadHandler.postDelayed(readBackTask, READ_BACK_DELAY_MS);
        }
        renderRows();
    }

    boolean isMenuOpen() {
        return menuOverlay.isShowing();
    }

    void closeMenu() {
        close();
    }

    void toggleMenu() {
        if (menuOverlay.isShowing()) close(); else open();
    }

    private void open() {
        if (!menuOverlay.show()) return;
        Log.d(Logging.TAG, "menu open" + (menuOverlay.isBlurBehindUsed() ? " (blur behind)" : " (solid panel)"));
        menuOpenListener.accept(true);
        selectedRowIndex = 0;
        pendingRowIndex = -1;
        renderRows();
        menuOverlay.setSelectedRow(selectedRowIndex);
        requestGeneration++;
        readBackStatus();
        restartIdleTimer();
    }

    private void close() {
        mainThreadHandler.removeCallbacks(idleHideTask);
        if (!menuOverlay.isShowing()) return;
        Log.d(Logging.TAG, "menu close");
        menuOverlay.fadeOut();
        menuOpenListener.accept(false);
    }

    private void moveSelection(int direction) {
        selectedRowIndex = Math.max(0, Math.min(ROW_COUNT - 1, selectedRowIndex + direction));
        Log.d(Logging.TAG, "menu row " + selectedRowIndex);
        menuOverlay.setSelectedRow(selectedRowIndex);
        restartIdleTimer();
    }

    private void activateSelectedRow(int direction) {
        restartIdleTimer();
        if (lastStatus == null || pendingRowIndex >= 0) return;
        boolean isReceiverOn = lastStatus.isPoweredOn;
        if (selectedRowIndex != ReceiverMenuOverlay.ROW_POWER && !isReceiverOn) return; // dimmed rows do nothing
        final int rowIndex = selectedRowIndex;
        final int generationAtSend = ++requestGeneration;
        Consumer<Integer> onResponse = responseCode -> {
            if (responseCode != YamahaReceiverClient.RESPONSE_CODE_OK) {
                Log.w(Logging.TAG, "menu row " + rowIndex + " refused, code " + responseCode);
            }
            if (generationAtSend != requestGeneration) return;
            mainThreadHandler.removeCallbacks(readBackTask);
            mainThreadHandler.postDelayed(readBackTask, READ_BACK_DELAY_MS);
        };
        switch (rowIndex) {
            case ReceiverMenuOverlay.ROW_POWER:
                receiverClient.setPowerOn(!isReceiverOn, onResponse);
                break;
            case ReceiverMenuOverlay.ROW_BASS: {
                // A slider: show the new value at once and let further presses pile up; the read-back after
                // the last one confirms. No pending mark, so holding the key is not throttled by round trips.
                int newBassUnits = lastStatus.bassUnits + direction * BASS_UNITS_PER_STEP;
                if (newBassUnits % 2 != 0) newBassUnits -= direction; // from a half-dB value, land on the next whole dB
                newBassUnits = Math.max(capabilities.bassMinUnits, Math.min(capabilities.bassMaxUnits, newBassUnits));
                if (newBassUnits == lastStatus.bassUnits) return;
                lastStatus = lastStatus.withBassUnits(newBassUnits);
                lastBassSendAtMs = SystemClock.elapsedRealtime();
                receiverClient.setBass(newBassUnits, onResponse);
                Log.d(Logging.TAG, "menu bass -> " + newBassUnits);
                renderRows();
                return;
            }
            case ReceiverMenuOverlay.ROW_EXTRA_BASS:
                receiverClient.setExtraBass(!lastStatus.isExtraBassOn, onResponse);
                break;
            case ReceiverMenuOverlay.ROW_ENHANCER:
                receiverClient.setEnhancer(!lastStatus.isEnhancerOn, onResponse);
                break;
            case ReceiverMenuOverlay.ROW_SOUND_PROGRAM:
                receiverClient.setSoundProgram(neighbourId(capabilities.soundPrograms, lastStatus.soundProgramId, direction), onResponse);
                break;
            case ReceiverMenuOverlay.ROW_INPUT:
                receiverClient.setInput(neighbourId(capabilities.inputs, lastStatus.inputId, direction), onResponse);
                break;
            default:
                return;
        }
        pendingRowIndex = rowIndex;
        Log.d(Logging.TAG, "menu row " + rowIndex + " -> sent " + (direction > 0 ? "next" : "previous"));
        menuOverlay.setRow(rowIndex, pendingText, true);
    }

    private void readBackStatus() {
        final int generationAtRead = requestGeneration;
        receiverClient.fetchStatus(status -> {
            if (generationAtRead != requestGeneration) return;
            pendingRowIndex = -1;
            if (status != null) lastStatus = status;
            renderRows();
        });
    }

    private void renderRows() {
        if (!menuOverlay.isShowing()) return;
        if (lastStatus == null) {
            for (int rowIndex = 0; rowIndex < ROW_COUNT; rowIndex++) menuOverlay.setRow(rowIndex, pendingText, rowIndex == ReceiverMenuOverlay.ROW_POWER);
            return;
        }
        boolean isReceiverOn = lastStatus.isPoweredOn;
        setRowUnlessPending(ReceiverMenuOverlay.ROW_POWER, isReceiverOn ? onText : standbyText, true);
        setRowUnlessPending(ReceiverMenuOverlay.ROW_BASS, formatBass(lastStatus.bassUnits), isReceiverOn);
        setRowUnlessPending(ReceiverMenuOverlay.ROW_EXTRA_BASS, lastStatus.isExtraBassOn ? onText : offText, isReceiverOn);
        setRowUnlessPending(ReceiverMenuOverlay.ROW_ENHANCER, lastStatus.isEnhancerOn ? onText : offText, isReceiverOn);
        setRowUnlessPending(ReceiverMenuOverlay.ROW_SOUND_PROGRAM, capabilities.displayNameFor(lastStatus.soundProgramId), isReceiverOn);
        setRowUnlessPending(ReceiverMenuOverlay.ROW_INPUT, capabilities.displayNameFor(lastStatus.inputId), isReceiverOn);
    }

    private void setRowUnlessPending(int rowIndex, String valueText, boolean isEnabled) {
        menuOverlay.setRow(rowIndex, rowIndex == pendingRowIndex ? pendingText : valueText, isEnabled);
    }

    private void restartIdleTimer() {
        mainThreadHandler.removeCallbacks(idleHideTask);
        mainThreadHandler.postDelayed(idleHideTask, IDLE_HIDE_DELAY_MS);
    }

    /** Bass in dB from the receiver's 0.5 dB units, e.g. "+1.5 dB", "0 dB", "−3 dB". */
    private static String formatBass(int bassUnits) {
        if (bassUnits == 0) return "0 dB";
        double bassDb = Math.abs(bassUnits) * 0.5;
        String number = bassDb == Math.floor(bassDb) ? String.format(Locale.US, "%.0f", bassDb) : String.format(Locale.US, "%.1f", bassDb);
        return (bassUnits > 0 ? "+" : "\u2212") + number + " dB";
    }

    /** The option after (direction 1) or before (direction -1) the current one, wrapping around; the first when unknown. */
    private static String neighbourId(List<ReceiverCapabilities.Option> options, String currentId, int direction) {
        int currentIndex = -1;
        for (int i = 0; i < options.size(); i++) if (options.get(i).id.equals(currentId)) currentIndex = i;
        if (currentIndex < 0) return options.get(0).id;
        return options.get(Math.floorMod(currentIndex + direction, options.size())).id;
    }
}
