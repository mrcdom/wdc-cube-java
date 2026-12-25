package br.com.wdc.framework.cube.remote.bridge.java.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


/**
 * Thread-safe registry of all scopes currently active in the session.
 * <p>
 * Updated by each incoming server message. Views are added/replaced on
 * {@code scopes} payloads and removed on {@code releasedViews} payloads.
 */
public final class ScopeMap {

    private final ConcurrentHashMap<String, ScopeSnapshot> map = new ConcurrentHashMap<>();

    /** The key that marks a scope sent as a patch: its fields are merged into what the map has. */
    public static final String PATCH = "~";

    /**
     * Applies a list of scope objects from the server {@code "scopes"} array. Each object must contain a {@code "#"}
     * field with the instanceId. An object marked {@code "~": true} is a patch: each field it carries replaces the one
     * before, a {@code null} removes it, and the fields it does not carry stay; any other object replaces the scope
     * whole.
     *
     * @return the scopes as they are after it, in the order received
     */
    @SuppressWarnings("unchecked")
    public List<ScopeSnapshot> applyScopes(List<Object> scopeList) {
        if (scopeList == null) return List.of();
        var applied = new ArrayList<ScopeSnapshot>(scopeList.size());
        for (Object rawScope : scopeList) {
            if (rawScope instanceof Map<?, ?> rawMap) {
                var values = new HashMap<String, Object>((Map<String, Object>) rawMap);
                String instanceId = String.valueOf(values.remove("#"));
                boolean patch = Boolean.TRUE.equals(values.remove(PATCH));
                if (instanceId != null && !instanceId.equals("null")) {
                    var snapshot = map.compute(instanceId, (id, before) -> {
                        if (!patch || before == null) {
                            values.values().removeIf(java.util.Objects::isNull);
                            return new ScopeSnapshot(id, values);
                        }
                        var merged = new HashMap<String, Object>(before.values());
                        values.forEach((k, v) -> {
                            if (v == null) {
                                merged.remove(k);
                            } else {
                                merged.put(k, v);
                            }
                        });
                        return new ScopeSnapshot(id, merged);
                    });
                    applied.add(snapshot);
                }
            }
        }
        return applied;
    }

    /**
     * Sets a field of a view's scope that the client keeps itself (the browser's {@code error} while it reconnects, the
     * {@code alertMessage} of a page that stopped), making the scope if there is none; {@code null} removes the field.
     * The host never sends such a field: a scope it sends whole replaces it.
     */
    public void setField(String instanceId, String field, Object value) {
        map.compute(instanceId, (id, before) -> {
            var values = new HashMap<String, Object>(before != null ? before.values() : Map.of());
            if (value == null) {
                values.remove(field);
            } else {
                values.put(field, value);
            }
            return new ScopeSnapshot(id, values);
        });
    }

    /**
     * Removes views listed in the server {@code "releasedViews"} array.
     */
    public void applyReleased(List<String> releasedIds) {
        if (releasedIds == null) return;
        releasedIds.forEach(map::remove);
    }

    /**
     * Keeps only the views listed in the server {@code "activeViews"} array, and {@code kept}, the browser view, which
     * the client keeps itself.
     */
    public void applyActive(List<String> activeIds, String kept) {
        var alive = new HashSet<>(activeIds);
        map.keySet().removeIf(id -> !id.equals(kept) && !alive.contains(id));
    }

    /**
     * Returns the current snapshot for a given instanceId, or {@code null} if not present.
     */
    public ScopeSnapshot get(String instanceId) {
        return map.get(instanceId);
    }

    /**
     * Returns the snapshots of all currently active scopes.
     */
    public Collection<ScopeSnapshot> all() {
        return Collections.unmodifiableCollection(map.values());
    }

    /**
     * Returns the snapshots of all active scopes whose instanceId belongs to the given classId,
     * sorted by instance number descending so that the most recently created instance comes first.
     * <p>
     * The instanceId format is {@code "classId:instanceNumber"} (e.g., {@code "productList:1"}).
     * This method matches snapshots where {@code instanceId.startsWith(classId + ":")}.
     * <p>
     * The server may keep stale instances in the map if it does not send {@code releasedViews}
     * for them (e.g., when navigating away from a product to another product). Sorting by
     * instance number descending ensures {@code findFirst()} returns the most recent instance.
     */
    public Collection<ScopeSnapshot> allByClassId(String classId) {
        String prefix = classId + ":";
        return map.values().stream()
                .filter(snapshot -> snapshot.instanceId().startsWith(prefix))
                .sorted(Comparator.comparingInt(ScopeMap::instanceNumber).reversed())
                .toList();
    }

    private static int instanceNumber(ScopeSnapshot snapshot) {
        String id = snapshot.instanceId();
        int colon = id.lastIndexOf(':');
        if (colon < 0) return 0;
        try {
            return Integer.parseInt(id.substring(colon + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Returns the number of active views in the session.
     */
    public int size() {
        return map.size();
    }

    /**
     * Clears all scopes (a page that starts again).
     */
    public void clear() {
        map.clear();
    }
}
