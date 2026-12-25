package br.com.wdc.framework.cube.remote.bridge.java;

import java.util.LinkedHashMap;
import java.util.Map;

import br.com.wdc.framework.commons.storage.ClientStorage;

/**
 * A {@link ClientStorage} in memory that lists what it keeps ({@link #all()}), as the client's storage goes to the
 * host: what a {@link HostClient} keeps when it is given no storage of its own. Its {@link #secure()} view is another
 * map, as {@code persistent-secure} is another scope of the protocol's {@code storage}.
 */
public final class MapClientStorage implements ClientStorage {

    private final Map<String, String> map = new LinkedHashMap<>();
    private final MapClientStorage secure;

    public MapClientStorage() {
        this.secure = new MapClientStorage(null);
    }

    private MapClientStorage(MapClientStorage secure) {
        this.secure = secure;
    }

    @Override
    public ClientStorage secure() {
        return secure != null ? secure : this;
    }

    @Override
    public synchronized String get(String key) {
        return map.get(key);
    }

    @Override
    public synchronized void set(String key, String value) {
        if (value != null) {
            map.put(key, value);
        } else {
            map.remove(key);
        }
    }

    @Override
    public synchronized void remove(String key) {
        map.remove(key);
    }

    @Override
    public synchronized Map<String, String> all() {
        return new LinkedHashMap<>(map);
    }
}
