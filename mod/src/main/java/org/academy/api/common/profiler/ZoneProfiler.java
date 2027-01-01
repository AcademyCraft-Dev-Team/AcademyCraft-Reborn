package org.academy.api.common.profiler;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ZoneProfiler {
    public static final String ROOT = "root";
    public static final char PATH_SEPARATOR = '\u001e';

    private static final Logger LOGGER = LoggerFactory.getLogger("AcademyProfiler");
    private static final ConcurrentHashMap<Long, ZoneSession> sessions = new ConcurrentHashMap<>();
    private static final Map<Long, WeakReference<Thread>> owners = new HashMap<>();
    private static final Map<String, ZoneSession> completed = new LinkedHashMap<>();
    private static volatile boolean enabled = false;
    private static Map<String, ZoneSnapshot> last = Map.of();
    private static int registrations;

    private ZoneProfiler() {
    }

    private static @Nullable ZoneSession session() {
        var thread = Thread.currentThread();
        var id = thread.threadId();
        var current = sessions.get(id);
        if (current != null) return current;
        synchronized (ZoneProfiler.class) {
            if (!enabled) return null;
            if (++registrations % 64 == 0) collectFinished();
            var created = new ZoneSession(id, thread.getName());
            owners.put(id, new WeakReference<>(thread));
            sessions.put(id, created);
            return created;
        }
    }

    private static void collectFinished() {
        var it = owners.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var thread = entry.getValue().get();
            if (thread != null && thread.isAlive()) continue;
            archive(entry.getKey());
            it.remove();
        }
    }

    private static void archive(long id) {
        var previous = sessions.remove(id);
        if (previous == null) return;
        var name = previous.getName();
        if (completed.size() >= 256 && !completed.containsKey(name)) name = "Other threads";
        completed.computeIfAbsent(name, key -> new ZoneSession(id, key)).merge(previous);
    }

    static synchronized void unregisterThread(Thread thread) {
        owners.remove(thread.threadId());
        archive(thread.threadId());
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static synchronized void setEnabled(boolean value) {
        if (enabled == value) return;
        if (value) {
            reset();
            enabled = true;
        } else {
            enabled = false;
            last = capture();
            clearSessions();
        }
    }

    public static void push(String name) {
        if (!enabled) return;
        var session = session();
        if (session != null) session.push(name);
    }

    public static void pop() {
        if (!enabled) return;
        var session = sessions.get(Thread.currentThread().threadId());
        if (session != null) session.pop();
    }

    public static void popPush(String name) {
        if (!enabled) return;
        pop();
        push(name);
    }

    public static void incrementCounter(String name, int amount) {
        if (!enabled) return;
        var session = session();
        if (session != null) session.incrementCounter(name, amount);
    }

    private static void clearSessions() {
        sessions.clear();
        owners.clear();
        completed.clear();
        registrations = 0;
    }

    public static synchronized void reset() {
        clearSessions();
        last = Map.of();
    }

    public static synchronized List<String> threadNames() {
        if (!enabled) return last.keySet().stream().sorted().toList();
        collectFinished();
        var names = new TreeSet<>(completed.keySet());
        for (var session : sessions.values()) names.add(session.getName());
        return List.copyOf(names);
    }

    public static synchronized Map<String, ZoneSnapshot> snapshot() {
        return enabled ? capture() : new LinkedHashMap<>(last);
    }

    private static Map<String, ZoneSnapshot> capture() {
        collectFinished();
        var totals = new LinkedHashMap<String, ZoneSession>();
        for (var source : completed.values()) merge(totals, source);
        for (var source : sessions.values()) merge(totals, source);
        var result = new LinkedHashMap<String, ZoneSnapshot>();
        totals.forEach((name, session) -> result.put(name, session.snapshot()));
        return result;
    }

    private static void merge(Map<String, ZoneSession> totals, ZoneSession source) {
        totals.computeIfAbsent(source.getName(), name -> new ZoneSession(source.getThreadId(), name)).merge(source);
    }

    static void logUnbalancedPop(String threadName) {
        LOGGER.warn("ZoneProfiler: unbalanced pop() on thread '{}' (missing push)", threadName);
    }

    static int colorOf(String name) {
        return (name.hashCode() & 11184810) - 12303292;
    }
}
