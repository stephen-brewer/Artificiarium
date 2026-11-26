package artificiarium.sandbox.util

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.collections.immutable.persistentMapOf

class ConcurrentImmutableMap<K, V> {
    private val mutex = Mutex()
    private var map = persistentMapOf<K, V>()

    suspend fun add(key: K, value: V) = mutex.withLock { map = map.put(key, value) }

    suspend fun addIfAbsent(key: K, value: V): Boolean = mutex.withLock {
        if (map.containsKey(key)) {
            false
        } else {
            map = map.put(key, value)
            true
        }
    }

    suspend fun take(key: K): V? = mutex.withLock {
        val value = map[key]
        if (value != null) map = map.remove(key)
        value
    }

    suspend fun snapshot(): Map<K, V> = mutex.withLock { map }
}
