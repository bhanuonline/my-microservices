package com.example.partnerapi.cache;

/** Lua used by {@link ProductCache}; public so it can be tested against a real Redis. */
public final class ProductCacheScripts {

    /**
     * KEYS[1]; ARGV version, value, ttl ms. Stores the value unless the key holds a newer version
     * (an entry {@code v|n|...} or a tombstone {@code t|n}). Returns 1 if stored, 0 if refused.
     */
    public static final String GUARDED_SET = """
            local current = redis.call('GET', KEYS[1])
            if current then
              local v = tonumber(string.match(current, '^%a|(%d+)'))
              if v and v > tonumber(ARGV[1]) then
                return 0
              end
            end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """;

    private ProductCacheScripts() {
    }
}
