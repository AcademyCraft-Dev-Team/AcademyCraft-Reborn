package org.academy.internal.client.time;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Retains legacy external disable requests separately from their immune effective state. */
public final class TemporalBindingRestrictions {
    private final Map<String, Boolean> previous = new HashMap<>();
    private final Set<String> disabledByOwner = new HashSet<>();

    public boolean externalWrite(String key, boolean enabled, boolean current, boolean immune) {
        if (enabled) {
            var original = previous.remove(key);
            return !disabledByOwner.contains(key) && (original == null || original);
        }
        var original = previous.computeIfAbsent(key, ignored -> current);
        return immune && original;
    }

    public void ownedWrite(String key) {
        previous.remove(key);
        disabledByOwner.remove(key);
    }

    public void ownedWrite(String key, boolean enabled) {
        previous.remove(key);
        if (enabled) disabledByOwner.remove(key);
        else disabledByOwner.add(key);
    }

    public Map<String, Boolean> effectiveStates(boolean immune) {
        return effectiveStates(immune, ignored -> false);
    }

    public Map<String, Boolean> effectiveStates(boolean immune, Predicate<String> independent) {
        var result = new HashMap<String, Boolean>();
        previous.forEach((key, original) -> result.put(key, (immune || independent.test(key)) && original));
        return result;
    }

    public Map<String, Boolean> clear() {
        var restored = Map.copyOf(previous);
        previous.clear();
        return restored;
    }
}
