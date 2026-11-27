package com.fintech.livecoding.p01_lru;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Task 1 (20 min): LRU cache with O(1) get/put. HashMap for lookup + doubly linked list for recency
 * (head = most recent, tail = eviction candidate). Sentinel nodes remove null checks.
 * Not thread-safe by design; {@link #synchronizedView} or a lock wraps it (talk about why ConcurrentHashMap alone
 * is not enough: the list and map must change together).
 */
public class LruCache<K, V> {

    private static final class Node<K, V> {
        K key; V value; Node<K, V> prev, next;
        Node(K key, V value) { this.key = key; this.value = value; }
    }

    private final int capacity;
    private final Map<K, Node<K, V>> index = new HashMap<>();
    private final Node<K, V> head = new Node<>(null, null), tail = new Node<>(null, null);
    private int evictions;

    public LruCache(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("capacity must be > 0");
        this.capacity = capacity;
        head.next = tail;
        tail.prev = head;
    }

    public Optional<V> get(K key) {
        Node<K, V> n = index.get(key);
        if (n == null) return Optional.empty();
        moveToFront(n);
        return Optional.ofNullable(n.value);
    }

    public void put(K key, V value) {
        Node<K, V> n = index.get(key);
        if (n != null) {
            n.value = value;
            moveToFront(n);
            return;
        }
        if (index.size() == capacity) {
            Node<K, V> lru = tail.prev;
            unlink(lru);
            index.remove(lru.key);
            evictions++;
        }
        n = new Node<>(key, value);
        index.put(key, n);
        linkFront(n);
    }

    public int size() { return index.size(); }
    public int evictions() { return evictions; }

    private void moveToFront(Node<K, V> n) { unlink(n); linkFront(n); }
    private void unlink(Node<K, V> n) { n.prev.next = n.next; n.next.prev = n.prev; }
    private void linkFront(Node<K, V> n) { n.next = head.next; n.prev = head; head.next.prev = n; head.next = n; }

    /** The 3-line answer an interviewer also wants to hear about. */
    public static <K, V> Map<K, V> withLinkedHashMap(int capacity) {
        return new LinkedHashMap<>(16, 0.75f, true) {          // accessOrder = true
            @Override protected boolean removeEldestEntry(Map.Entry<K, V> eldest) { return size() > capacity; }
        };
    }

    public static <K, V> LruCache<K, V> synchronizedView(int capacity) {
        return new LruCache<>(capacity) {
            @Override public synchronized Optional<V> get(K key) { return super.get(key); }
            @Override public synchronized void put(K key, V value) { super.put(key, value); }
            @Override public synchronized int size() { return super.size(); }
        };
    }
}
