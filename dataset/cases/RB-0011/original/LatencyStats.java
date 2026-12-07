package com.acme.metrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LatencyStats {
    public long average(List<Long> samples) {
        if (samples.isEmpty()) {
            return 0L;
        }
        long sum = 0;
        for (long s : samples) {
            sum += s;
        }
        return sum / samples.size();
    }

    public long percentile(List<Long> samples, int p) {
        if (samples.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(samples);
        Collections.sort(sorted);
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, index));
    }
}
