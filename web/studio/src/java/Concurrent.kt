package java.util.concurrent

class ConcurrentHashMap<K, V> : MutableMap<K, V> by HashMap<K, V>() {
    companion object { fun <T> newKeySet(): MutableSet<T> = HashSet() }
}
