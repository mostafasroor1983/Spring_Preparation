package com.fintech.problems.p16_top_k_merchants;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * P16: running top-K merchants by volume over a stream of payments.
 * Ingest O(1) (hash map merge); query O(n log k) with a size-k min-heap: better than sorting all n when k << n.
 * At very large scale: approximate with Count-Min Sketch + heap (bounded memory), or pre-aggregate per partition
 * and merge the partial top-Ks (exact only if each partition keeps more than k candidates).
 */
public class TopMerchants {

    public record Entry(String merchant, BigDecimal volume) {}

    private final ConcurrentHashMap<String, BigDecimal> volume = new ConcurrentHashMap<>();

    public void record(String merchant, BigDecimal amount) {
        volume.merge(merchant, amount, BigDecimal::add);
    }

    public List<Entry> top(int k) {
        if (k <= 0) return List.of();
        Comparator<Entry> byVolumeThenName = Comparator.comparing(Entry::volume).thenComparing(Entry::merchant, Comparator.reverseOrder());
        PriorityQueue<Entry> heap = new PriorityQueue<>(byVolumeThenName);          // min-heap: weakest of the current top at the root
        for (var e : volume.entrySet()) {
            Entry candidate = new Entry(e.getKey(), e.getValue());
            if (heap.size() < k) heap.add(candidate);
            else if (byVolumeThenName.compare(candidate, heap.peek()) > 0) { heap.poll(); heap.add(candidate); }
        }
        List<Entry> out = new ArrayList<>(heap);
        out.sort(byVolumeThenName.reversed());
        return out;
    }
}
