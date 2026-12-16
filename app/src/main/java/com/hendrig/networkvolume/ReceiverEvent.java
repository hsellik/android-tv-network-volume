package com.hendrig.networkvolume;

/** One main-zone change report from the receiver's UDP stream. A field is null when the event did not carry it. */
final class ReceiverEvent {
    final Integer volumeUnits;
    final Boolean isMuted;
    final Boolean isPoweredOn;
    final String inputId;
    final String soundProgramId;
    final Boolean isExtraBassOn;
    final Boolean isEnhancerOn;
    final Integer bassUnits;
    /** The receiver changed something it does not spell out in the event; a status fetch has the detail. */
    final boolean isStatusUpdated;

    ReceiverEvent(Integer volumeUnits, Boolean isMuted, Boolean isPoweredOn, String inputId, String soundProgramId,
                  Boolean isExtraBassOn, Boolean isEnhancerOn, Integer bassUnits, boolean isStatusUpdated) {
        this.volumeUnits = volumeUnits;
        this.isMuted = isMuted;
        this.isPoweredOn = isPoweredOn;
        this.inputId = inputId;
        this.soundProgramId = soundProgramId;
        this.isExtraBassOn = isExtraBassOn;
        this.isEnhancerOn = isEnhancerOn;
        this.bassUnits = bassUnits;
        this.isStatusUpdated = isStatusUpdated;
    }

    boolean isEmpty() {
        return volumeUnits == null && isMuted == null && isPoweredOn == null
                && inputId == null && soundProgramId == null && isExtraBassOn == null && isEnhancerOn == null
                && bassUnits == null && !isStatusUpdated;
    }
}
