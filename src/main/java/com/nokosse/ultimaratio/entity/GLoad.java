package com.nokosse.ultimaratio.entity;

/**
 * Positive G only, lighter than DCS. A pilot's "dose" fills above SAFE and drains below it: 0 = clear,
 * from GREY the sight tunnels, 1 = G-LOC. From a fresh pilot: never below 4.5 G, ~9 s at 7.5 G, ~6 s at 9 G, never under 5 s.
 * A G-suit doubles those times and drains the dose twice as fast.
 * Self-check: java -ea src/main/java/com/nokosse/ultimaratio/entity/GLoad.java
 */
public final class GLoad {
    public static final float SAFE = 4.5F, GREY = 0.25F;
    private static final float MAX_EXCESS = 5F, BUDGET = 28F, RECOVERY = 1F, WAKE = 0.65F;
    public static final int KNOCKOUT_TICKS = 80;

    private float g = 1F, dose;
    private int out;

    /** One tick. @param pull the nose's turn towards the pilot's head since last tick, radians; @param speed m/s. */
    public void tick(double pull, double speed, boolean suit) {
        float raw = (float) Math.max(0, Math.min(12, 1 + speed * pull * 20 / 9.81));
        this.g += (raw - this.g) * 0.2F;
        if (this.out > 0) {
            if (--this.out == 0) {
                this.dose = WAKE;
            }
            return;
        }
        float rate = this.g > SAFE ? Math.min(this.g - SAFE, MAX_EXCESS) : (this.g - SAFE) * RECOVERY;
        if (suit) {
            rate *= rate > 0 ? 0.5F : 2F;
        }
        this.dose = Math.max(0, this.dose + rate / (BUDGET * 20));
        if (this.dose >= 1) {
            this.dose = 1;
            this.out = KNOCKOUT_TICKS;
        }
    }

    /** The G-force turned off: the pilot stays fresh. */
    void clear() {
        this.dose = 0;
        this.out = 0;
    }

    public float g() {
        return this.g;
    }

    public float dose() {
        return this.dose;
    }

    public boolean knockedOut() {
        return this.out > 0;
    }

    public static void main(String[] args) {
        double speed = 100;
        assert secondsToLoc(speed, 4.4, false) < 0 : "a sustained turn under SAFE never blacks out";
        double at75 = secondsToLoc(speed, 7.5, false), at9 = secondsToLoc(speed, 9, false), at12 = secondsToLoc(speed, 12, false);
        assert at75 > 8.5 && at75 < 11 : at75;
        assert at9 > 5.5 && at9 < 7.5 : at9;
        assert at12 > 5 : at12;
        GLoad pilot = new GLoad();
        while (!pilot.knockedOut()) {
            pilot.tick(pull(speed, 9), speed, false);
        }
        for (int i = 0; i < KNOCKOUT_TICKS; i++) {
            pilot.tick(0, speed, false);
        }
        assert !pilot.knockedOut() && pilot.dose() == WAKE : "wakes up still greyed";
        for (int i = 0; i < 160; i++) {
            pilot.tick(0, speed, false);
        }
        assert pilot.dose() == 0 : "clear after 8 s level";
        pilot.tick(-1, speed, false);
        assert pilot.g() >= 0 : "pushing never counts";
        double suited = secondsToLoc(speed, 9, true);
        assert suited > 2 * at9 - 1 && suited < 2 * at9 + 1 : suited;
        System.out.println("GLoad ok: 7.5 G " + at75 + " s, 9 G " + at9 + " s");
    }

    private static double pull(double speed, double g) {
        return (g - 1) * 9.81 / speed / 20;
    }

    private static double secondsToLoc(double speed, double g, boolean suit) {
        GLoad pilot = new GLoad();
        for (int tick = 1; tick <= 2400; tick++) {
            pilot.tick(pull(speed, g), speed, suit);
            if (pilot.knockedOut()) {
                return tick / 20.0;
            }
        }
        return -1;
    }
}
