package com.dani.twradio;

/**
 * The "translator" between the app and one kind of car unit. The rest of the app only
 * says what it wants (tune to 97.5, seek up, AF on); a link turns that into the unit's
 * own language and reports back by filling in {@link RadioCore}'s state.
 *
 * Frequencies are always in the app's unit: FM in 10 kHz (9750 = 97.5 MHz), AM in kHz.
 */
interface RadioLink {
    /** Short name for the log: "TopWay", "FYT". */
    String name();

    /** Starts the connection. May finish later (FYT binds a service); the link then calls
     *  {@link RadioCore#linkUp} or {@link RadioCore#linkDown}. False = cannot work here. */
    boolean open();

    void close();

    /** Ask the unit for everything it knows now (frequency, band, flags, range). */
    void requestState();

    void tune(int raw);
    void seek(boolean up);
    void step(boolean up);
    /** Listen through the band without storing anything. */
    void browseScan();
    /** 0/1 FM, 2 AM. */
    void setBand(int band);
    void gotoPreset(int index);
    void setAf(boolean on);
    void setReg(boolean on);
    void setLoc(boolean on);

    /** Make the radio the sound source. */
    void takeAudio();
    /** Let the radio go silent (Back on the main screen, like the stock app). */
    void radioOff();
    /** The radio screen came to the front / left it. */
    void setForeground(boolean fg);

    /** True when a direct tune always lands (no stepping fallback): FYT, Jancar. */
    default boolean directTrusted() { return false; }

    /** True when the unit reports "seeking" in statusFlags 0x80 while a seek runs. */
    default boolean reportsSeeking() { return false; }

    /** A raw TopWay message (diagnostics only). Other links ignore it. */
    void raw(int what, int a1, int a2, int argc);
}
