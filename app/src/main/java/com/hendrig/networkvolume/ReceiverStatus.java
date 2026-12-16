package com.hendrig.networkvolume;

/** A snapshot of the receiver's main zone as reported by the receiver itself. */
final class ReceiverStatus {
    final int volumeUnits;
    final boolean isMuted;
    final boolean isPoweredOn;
    /** Receiver ids such as {@code hdmi1}, {@code straight}; empty when the reply lacked them. */
    final String inputId;
    final String soundProgramId;
    final boolean isExtraBassOn;
    final boolean isEnhancerOn;
    /** Tone-control bass in the receiver's units (0.5 dB each), e.g. -12..12. */
    final int bassUnits;

    ReceiverStatus(int volumeUnits, boolean isMuted, boolean isPoweredOn,
                   String inputId, String soundProgramId, boolean isExtraBassOn, boolean isEnhancerOn, int bassUnits) {
        this.volumeUnits = volumeUnits;
        this.isMuted = isMuted;
        this.isPoweredOn = isPoweredOn;
        this.inputId = inputId;
        this.soundProgramId = soundProgramId;
        this.isExtraBassOn = isExtraBassOn;
        this.isEnhancerOn = isEnhancerOn;
        this.bassUnits = bassUnits;
    }

    ReceiverStatus withBassUnits(int newBassUnits) {
        return new ReceiverStatus(volumeUnits, isMuted, isPoweredOn, inputId, soundProgramId, isExtraBassOn, isEnhancerOn, newBassUnits);
    }
}
