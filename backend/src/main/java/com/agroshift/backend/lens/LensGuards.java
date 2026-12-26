package com.agroshift.backend.lens;

import com.agroshift.backend.lens.LensModels.LensAnswer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Rate limits and idempotent replies. Both are synchronized because requests arrive on many threads. */
public final class LensGuards {
    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int MAX_REMEMBERED = 500;

    private final Clock clock;
    private final int perInstall;
    private final int global;
    private final Map<String, Deque<Instant>> installs = new HashMap<>();
    private final Deque<Instant> all = new ArrayDeque<>();
    private final Map<String, Remembered> answers = new LinkedHashMap<>(16, 0.75f, true);

    private record Remembered(LensAnswer answer, Instant at) {
    }

    public LensGuards(Clock clock, int perInstall, int global) {
        this.clock = clock;
        this.perInstall = perInstall;
        this.global = global;
    }

    /** Records one request and returns false when the install or the whole server is over its hourly limit. */
    public synchronized boolean tryAcquire(String installId) {
        Instant now = clock.instant();
        trim(all, now);
        if (all.size() >= global) {
            return false;
        }
        Deque<Instant> mine = installs.computeIfAbsent(installId, id -> new ArrayDeque<>());
        trim(mine, now);
        if (mine.size() >= perInstall) {
            return false;
        }
        mine.addLast(now);
        all.addLast(now);
        Iterator<Map.Entry<String, Deque<Instant>>> idle = installs.entrySet().iterator();
        while (idle.hasNext()) {
            Deque<Instant> times = idle.next().getValue();
            trim(times, now);
            if (times.isEmpty()) {
                idle.remove();
            }
        }
        return true;
    }

    public synchronized LensAnswer remembered(String key) {
        Remembered found = answers.get(key);
        if (found == null) {
            return null;
        }
        if (found.at().plus(WINDOW).isBefore(clock.instant())) {
            answers.remove(key);
            return null;
        }
        return found.answer();
    }

    public synchronized void remember(String key, LensAnswer answer) {
        answers.put(key, new Remembered(answer, clock.instant()));
        if (answers.size() > MAX_REMEMBERED) {
            Iterator<String> oldest = answers.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private static void trim(Deque<Instant> times, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!times.isEmpty() && times.peekFirst().isBefore(cutoff)) {
            times.removeFirst();
        }
    }
}
