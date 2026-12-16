package com.hendrig.networkvolume;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The choices the menu offers for sound program and input, in the order they cycle, with the
 * receiver's display names. Built from the receiver's own feature list when it answers, otherwise
 * from a built-in list that matches the RX-V685.
 */
final class ReceiverCapabilities {
    /** One selectable value: the receiver's id and the text shown to the user. */
    static final class Option {
        final String id;
        final String displayName;

        Option(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }
    }

    /** Sound programs shown first, in this order; the receiver's remaining programs follow. */
    private static final List<String> PREFERRED_SOUND_PROGRAM_IDS =
            Arrays.asList("straight", "surr_decoder", "2ch_stereo", "7ch_stereo");
    /** The only inputs the menu cycles through, in this order (a TV does not need the streaming services). */
    private static final List<String> MENU_INPUT_IDS = Arrays.asList(
            "hdmi1", "hdmi2", "hdmi3", "hdmi4", "hdmi5", "audio1", "audio2", "audio3", "audio4", "audio5",
            "av1", "av2", "aux", "bluetooth", "airplay");
    private static final Map<String, String> FALLBACK_NAMES = new LinkedHashMap<>();
    static {
        String[][] names = {
                {"straight", "Straight"}, {"surr_decoder", "Surround Decoder"}, {"2ch_stereo", "2ch Stereo"},
                {"7ch_stereo", "7ch Stereo"}, {"standard", "Standard"}, {"spectacle", "Spectacle"},
                {"sci-fi", "Sci-Fi"}, {"adventure", "Adventure"}, {"drama", "Drama"}, {"mono_movie", "Mono Movie"},
                {"sports", "Sports"}, {"action_game", "Action Game"}, {"roleplaying_game", "Roleplaying Game"},
                {"music_video", "Music Video"}, {"munich", "Hall in Munich"}, {"vienna", "Hall in Vienna"},
                {"chamber", "Chamber"}, {"cellar_club", "Cellar Club"}, {"roxy_theatre", "The Roxy Theatre"},
                {"bottom_line", "The Bottom Line"},
                {"hdmi1", "HDMI1"}, {"hdmi2", "HDMI2"}, {"hdmi3", "HDMI3"}, {"hdmi4", "HDMI4"}, {"hdmi5", "HDMI5"},
                {"audio1", "AUDIO1"}, {"audio2", "AUDIO2"}, {"audio3", "AUDIO3"}, {"audio4", "AUDIO4"},
                {"audio5", "AUDIO5"}, {"av1", "AV1"}, {"av2", "AV2"}, {"aux", "AUX"}, {"bluetooth", "Bluetooth"},
                {"airplay", "AirPlay"}};
        for (String[] pair : names) FALLBACK_NAMES.put(pair[0], pair[1]);
    }

    /** The RX-V685's tone-control range: ±12 units of 0.5 dB. */
    static final int DEFAULT_BASS_MIN_UNITS = -12;
    static final int DEFAULT_BASS_MAX_UNITS = 12;

    final List<Option> soundPrograms;
    final List<Option> inputs;
    final int bassMinUnits;
    final int bassMaxUnits;

    private ReceiverCapabilities(List<Option> soundPrograms, List<Option> inputs, int bassMinUnits, int bassMaxUnits) {
        this.soundPrograms = soundPrograms;
        this.inputs = inputs;
        this.bassMinUnits = bassMinUnits;
        this.bassMaxUnits = bassMaxUnits;
    }

    /**
     * @param receiverSoundProgramIds the receiver's sound_program_list, or null when unknown
     * @param receiverInputIds the receiver's input_list, or null when unknown
     * @param displayNames id to text from the receiver's name table; missing ids fall back to built-in names
     * @param bassMinUnits the receiver's tone-control minimum, or null for the built-in range
     * @param bassMaxUnits the receiver's tone-control maximum, or null for the built-in range
     */
    static ReceiverCapabilities build(List<String> receiverSoundProgramIds, List<String> receiverInputIds,
                                      Map<String, String> displayNames, Integer bassMinUnits, Integer bassMaxUnits) {
        List<String> programIds = new ArrayList<>(PREFERRED_SOUND_PROGRAM_IDS);
        List<String> receiverPrograms = receiverSoundProgramIds != null
                ? receiverSoundProgramIds : new ArrayList<>(programIdsFromFallback());
        programIds.retainAll(receiverPrograms);
        for (String programId : receiverPrograms) if (!programIds.contains(programId)) programIds.add(programId);

        List<String> inputIds = new ArrayList<>(MENU_INPUT_IDS);
        if (receiverInputIds != null) inputIds.retainAll(receiverInputIds);

        return new ReceiverCapabilities(toOptions(programIds, displayNames), toOptions(inputIds, displayNames),
                bassMinUnits != null ? bassMinUnits : DEFAULT_BASS_MIN_UNITS,
                bassMaxUnits != null ? bassMaxUnits : DEFAULT_BASS_MAX_UNITS);
    }

    static ReceiverCapabilities builtIn() {
        return build(null, null, FALLBACK_NAMES, null, null);
    }

    /** The display name for an id, from the lists or the built-in table; the id itself as a last resort. */
    String displayNameFor(String id) {
        for (Option option : soundPrograms) if (option.id.equals(id)) return option.displayName;
        for (Option option : inputs) if (option.id.equals(id)) return option.displayName;
        String fallbackName = FALLBACK_NAMES.get(id);
        return fallbackName != null ? fallbackName : id;
    }

    private static List<String> programIdsFromFallback() {
        List<String> programIds = new ArrayList<>();
        for (String id : FALLBACK_NAMES.keySet()) {
            if (MENU_INPUT_IDS.contains(id)) break; // inputs follow the programs in the table
            programIds.add(id);
        }
        return programIds;
    }

    private static List<Option> toOptions(List<String> ids, Map<String, String> displayNames) {
        List<Option> options = new ArrayList<>();
        for (String id : ids) {
            String name = displayNames != null ? displayNames.get(id) : null;
            if (name == null) name = FALLBACK_NAMES.get(id);
            options.add(new Option(id, name != null ? name : id));
        }
        return options;
    }
}
