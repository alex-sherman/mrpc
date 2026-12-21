package net.vector57.mrpc;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Created by Vector on 11/14/2016.
 */

public class PathCacheEntry {
    private static final long MISS_TIMEOUT_MS = 1000L;
    private static final int EVICT_MISS_THRESHOLD = 10;
    private static final long EVICT_MIN_AGE_MS = 10L * 60L * 1000L;

    public static class UUIDEntry {
        private transient long lastSeen;
        private transient long pendingSince;
        private transient int misses;
        String uuid;
        InetAddress address;

        UUIDEntry() { this(null, 0L, null); }
        UUIDEntry(String uuid, long lastSeen, InetAddress address) {
            this.uuid = uuid;
            this.lastSeen = lastSeen;
            this.pendingSince = 0L;
            this.misses = 0;
            this.address = address;
        }
    }

    private HashMap<String, UUIDEntry> entries = new HashMap<>();

    PathCacheEntry() { }

    PathCacheEntry(List<UUIDEntry> entries) {
        long now = System.currentTimeMillis();
        for (UUIDEntry entry : entries) {
            if (entry != null && entry.uuid != null) {
                entry.lastSeen = now;
                entry.pendingSince = 0L;
                entry.misses = 0;
                this.entries.put(entry.uuid, entry);
            }
        }
    }

    synchronized Collection<UUIDEntry> onSend() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, UUIDEntry>> iter = entries.entrySet().iterator();
        while (iter.hasNext()) {
            UUIDEntry entry = iter.next().getValue();
            if (entry.pendingSince != 0L && (now - entry.pendingSince) >= MISS_TIMEOUT_MS) {
                entry.misses++;
                if (entry.misses >= EVICT_MISS_THRESHOLD && (now - entry.lastSeen) >= EVICT_MIN_AGE_MS) {
                    iter.remove();
                    continue;
                }
            }
            entry.pendingSince = now;
        }
        return getUUIDs();
    }

    synchronized void onRecv(String uuid, InetAddress source) {
        entries.put(uuid, new UUIDEntry(uuid, System.currentTimeMillis(), source));
    }
    public List<InetAddress> getAddresses() {
        ArrayList<InetAddress> output = new ArrayList<>();
        for(UUIDEntry entry : entries.values()) {
            if(entry.address != null)
                output.add(entry.address);
        }
        return output;
    }
    synchronized Collection<UUIDEntry> getUUIDs() {
        return new ArrayList<UUIDEntry>(entries.values());
    }
}
