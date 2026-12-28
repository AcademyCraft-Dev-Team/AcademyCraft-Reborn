package org.academy.internal.server.world.level.storage;

import com.google.gson.annotations.SerializedName;
import org.academy.api.common.attribute.AbilityFactor;
import org.academy.internal.common.attribute.PropsMath;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Persistent, server-authoritative P.R.O.P.S state.
 */
public final class PropsData {
    public static final int CURRENT_VERSION = 1;
    private static final int VALID_LOCK_MASK = (1 << AbilityFactor.values().length) - 1;

    @SerializedName("version")
    private int version;
    @SerializedName("values")
    private double @Nullable [] values = new double[AbilityFactor.values().length];
    @SerializedName("lockedMask")
    private int lockedMask;
    @SerializedName("visitedStructures")
    private @Nullable Set<String> visitedStructures = new HashSet<>();
    @SerializedName("milestoneMask")
    private int milestoneMask;
    @SerializedName("started")
    private boolean started;
    @SerializedName("perceptionExperienceRemainder")
    private int perceptionExperienceRemainder;

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public double get(AbilityFactor factor) {
        return ensureContainers()[factor.ordinal()];
    }

    public boolean isStarted() {
        return started;
    }

    public boolean start() {
        if (started) return false;
        started = true;
        return true;
    }

    public void set(AbilityFactor factor, double value) {
        var current = ensureContainers();
        current[factor.ordinal()] = PropsMath.finiteNonNegative(value);
        enforceTotalLimit(current);
    }

    public void initialize(double @Nullable [] initialValues) {
        values = new double[AbilityFactor.values().length];
        if (initialValues != null) {
            for (var i = 0; i < Math.min(initialValues.length, values.length); i++) {
                values[i] = PropsMath.finiteNonNegative(initialValues[i]);
            }
        }
        enforceTotalLimit(values);
        perceptionExperienceRemainder = 0;
        version = CURRENT_VERSION;
    }

    public void reset() {
        version = CURRENT_VERSION;
        values = new double[AbilityFactor.values().length];
        lockedMask = 0;
        visitedStructures = new HashSet<>();
        milestoneMask = 0;
        started = false;
        perceptionExperienceRemainder = 0;
    }

    public double total() {
        return Arrays.stream(ensureContainers()).sum();
    }

    public boolean isLocked(AbilityFactor factor) {
        return (lockedMask & factor.bit()) != 0;
    }

    public boolean setLocked(AbilityFactor factor, boolean locked) {
        var oldMask = lockedMask;
        lockedMask = locked ? lockedMask | factor.bit() : lockedMask & ~factor.bit();
        lockedMask &= VALID_LOCK_MASK;
        return oldMask != lockedMask;
    }

    public int getLockedMask() {
        return lockedMask & VALID_LOCK_MASK;
    }

    public int getPerceptionExperienceRemainder() {
        return Math.clamp(perceptionExperienceRemainder, 0, 9);
    }

    public void setPerceptionExperienceRemainder(int remainder) {
        perceptionExperienceRemainder = Math.clamp(remainder, 0, 9);
    }

    public boolean hasVisitedStructure(String key) {
        ensureValues();
        return ensureVisitedStructures().contains(key);
    }

    public boolean visitStructure(String key) {
        ensureValues();
        return ensureVisitedStructures().add(key);
    }

    public boolean markMilestone(int bit) {
        if ((milestoneMask & bit) != 0) return false;
        milestoneMask |= bit;
        return true;
    }

    public boolean repair() {
        var beforeVersion = version;
        var beforeMask = lockedMask;
        var beforeMilestones = milestoneMask;
        var beforePerceptionExperienceRemainder = perceptionExperienceRemainder;
        var beforeValues = values == null ? null : values.clone();
        var missingStructures = visitedStructures == null;

        var current = ensureContainers();
        for (var i = 0; i < current.length; i++) {
            current[i] = PropsMath.finiteNonNegative(current[i]);
        }
        enforceTotalLimit(current);
        lockedMask &= VALID_LOCK_MASK;
        milestoneMask = Math.max(0, milestoneMask);
        setPerceptionExperienceRemainder(perceptionExperienceRemainder);
        if (version > CURRENT_VERSION) version = CURRENT_VERSION;

        return beforeVersion != version
                || beforeMask != lockedMask
                || beforeMilestones != milestoneMask
                || beforePerceptionExperienceRemainder != perceptionExperienceRemainder
                || missingStructures
                || beforeValues == null
                || !Arrays.equals(beforeValues, values);
    }

    public double[] copyValues() {
        return ensureContainers().clone();
    }

    private double[] ensureContainers() {
        var current = ensureValues();
        ensureVisitedStructures();
        return current;
    }

    private double[] ensureValues() {
        if (values == null || values.length != AbilityFactor.values().length) {
            var repaired = new double[AbilityFactor.values().length];
            if (values != null) System.arraycopy(values, 0, repaired, 0, Math.min(values.length, repaired.length));
            values = repaired;
        }
        return values;
    }

    private Set<String> ensureVisitedStructures() {
        if (visitedStructures == null) visitedStructures = new HashSet<>();
        return visitedStructures;
    }

    private static void enforceTotalLimit(double[] current) {
        var total = Arrays.stream(current).sum();
        if (total <= PropsMath.MAX_TOTAL) return;
        var scale = PropsMath.MAX_TOTAL / total;
        for (var i = 0; i < current.length; i++) current[i] *= scale;
    }
}
