package radio.spacia.transport

import kotlinx.coroutines.*
import radio.spacia.media.OpusFrame
import uniffi.moq.*
import java.io.IOException
import java.net.InetSocketAddress
import java.time.Instant
import java.util.HexFormat
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BiPredicate
import java.util.function.Consumer

/** Embedded moq-lite server. Each authenticated session sees one station origin. */
class MoqAudioServer(
    bind: InetSocketAddress,
    private val capabilities: CapabilityRegistry,
    private val authorized: BiPredicate<UUID, UUID>,
    private val maxClients: Int,
) : AutoCloseable {
    private val server = MoqServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val subscriptions = ConcurrentHashMap<UUID, Subscription>()
    private val closed = AtomicBoolean()
    private val endpoint: InetSocketAddress
    private val pin: ByteArray

    init {
        require(maxClients in 1..4224) { "Invalid client limit" }
        try {
            server.setBind("${bind.address.hostAddress}:${bind.port}")
            server.setTlsGenerate(listOf("localhost", bind.address.hostAddress))
            val address = runBlocking { withTimeout(5000) { server.listen() } }
            val separator = address.lastIndexOf(':')
            endpoint = InetSocketAddress(address.substring(0, separator).removeSurrounding("[", "]"), address.substring(separator + 1).toInt())
            pin = HexFormat.of().parseHex(server.certFingerprints().single().replace(":", ""))
            scope.launch {
                try {
                    while (isActive) {
                        val request = server.accept() ?: break
                        // Accept requests serially; bounded native accept queue holds one pending request.
                        request.use { authenticate(it) }
                    }
                } catch (_: CancellationException) {
                } catch (_: MoqException) {
                    close()
                }
            }
        } catch (error: Throwable) {
            server.cancel()
            server.close()
            scope.cancel()
            throw error
        }
    }

    private suspend fun authenticate(request: MoqRequest) {
        var subscription: Subscription? = null
        var lease: CapabilityRegistry.Grant? = null
        try {
            withTimeout(5000) {
                val station = runCatching { UUID.fromString(request.path().removePrefix("/")) }.getOrNull()
                val query = request.query().orEmpty()
                val token = if (query.matches(Regex("cap=[0-9a-f]{64}"))) HexFormat.of().parseHex(query.removePrefix("cap=")) else null
                val grant = capabilities.consumeGrant(token, Instant.now()).orElse(null)
                lease = grant
                if (closed.get() || request.transport() != MoqTransport.QUIC || station == null || grant == null ||
                    subscriptions.size >= maxClients || !authorized.test(grant.session(), station)) {
                    grant?.let { capabilities.releaseGrant(it) }
                    request.reject(403u)
                    return@withTimeout
                }
                val id = UUID.randomUUID()
                val origin = MoqOriginProducer(MoqOriginConfig(cacheCapacityBytes = 1_048_576uL))
                try {
                    val broadcast = origin.createBroadcast(station.toString())
                    try {
                        val track = broadcast.publishTrack("opus", MoqTrackInfo(maxAgeUs = 500_000uL))
                        broadcast.announce(MoqRoute())
                        subscription = Subscription(id, grant.session(), station, grant.expires(), origin, broadcast, track, grant)
                        request.setPublish(origin)
                        val session = request.accept()
                        subscription.session = session
                        synchronized(capabilities) {
                            if (closed.get() || !grant.valid() || !authorized.test(grant.session(), station)) {
                                throw IOException("Audio authorization was revoked")
                            }
                            subscriptions[id] = subscription
                        }
                        scope.launch {
                            try {
                                withTimeout(maxOf(1, java.time.Duration.between(Instant.now(), grant.expires()).toMillis())) {
                                    session.closed()
                                }
                            } catch (_: CancellationException) {
                            } catch (_: MoqException) {
                            } finally {
                                remove(subscription)
                            }
                        }
                    } catch (error: Throwable) {
                        if (subscription == null) broadcast.close()
                        throw error
                    }
                } catch (error: Throwable) {
                    if (subscription == null) origin.close()
                    throw error
                }
            }
        } catch (_: Exception) {
            subscription?.let { remove(it) } ?: lease?.let { capabilities.releaseGrant(it) }
            request.cancel()
        }
    }

    fun address(): InetSocketAddress = endpoint
    fun fingerprint(): ByteArray = pin.clone()
    fun subscriberCount(): Int = subscriptions.size

    /** Native track retention is capped by bytes and age; one 20 ms frame forms one group. */
    fun publish(station: UUID, frame: OpusFrame) {
        val payload = FrameWire.encode(frame)
        subscriptions.values.forEach { subscription ->
            if (subscription.station == station) {
                if (!subscription.expires.isAfter(Instant.now()) || !authorized.test(subscription.player, station)) {
                    remove(subscription)
                } else {
                    try {
                        synchronized(subscription) {
                            if (!subscription.closed.get()) {
                                subscription.track.writeFrame(MoqFrame(payload, (frame.sampleTime() * 1_000_000L / 48_000L).toULong()))
                            }
                        }
                    } catch (_: MoqException) {
                        remove(subscription)
                    }
                }
            }
        }
    }

    fun revoke(player: UUID) {
        capabilities.revoke(player)
        subscriptions.values.filter { it.player == player }.forEach(::remove)
    }

    private fun remove(subscription: Subscription) {
        subscriptions.remove(subscription.id, subscription)
        capabilities.releaseGrant(subscription.grant)
        synchronized(subscription) {
            if (subscription.closed.compareAndSet(false, true)) {
                subscription.session?.cancel(0u)
                subscription.track.close()
                subscription.broadcast.close()
                subscription.origin.close()
                subscription.session?.close()
            }
        }
    }

    override fun close() {
        val current = synchronized(capabilities) {
            if (!closed.compareAndSet(false, true)) return
            subscriptions.values.toList()
        }
        server.cancel()
        scope.cancel()
        current.forEach(::remove)
        server.close()
    }

    private class Subscription(
        val id: UUID, val player: UUID, val station: UUID, val expires: Instant,
        val origin: MoqOriginProducer, val broadcast: MoqBroadcastProducer, val track: MoqTrackProducer,
        val grant: CapabilityRegistry.Grant,
    ) {
        var session: MoqSession? = null
        val closed = AtomicBoolean()
    }
}

/** Java-facing receiver for one moq-lite station. Native TLS validates the bootstrapped pin. */
class MoqAudioClient private constructor(
    private val client: MoqClient,
    private val session: MoqSession,
    private val origin: MoqOriginConsumer,
    private val broadcast: MoqBroadcastConsumer,
    private val track: MoqTrackConsumer,
    receiver: Consumer<OpusFrame>,
) : AutoCloseable {
    private val closed = AtomicBoolean()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var error: IOException? = null

    init {
        scope.launch {
            try {
                var epoch: UUID? = null
                var sequence = -1L
                while (isActive) {
                    val incoming = track.readFrame() ?: break
                    val frame = FrameWire.decode(incoming.payload)
                    if (frame.epoch() != epoch) { epoch = frame.epoch(); sequence = -1 }
                    if (frame.sequence() > sequence) {
                        sequence = frame.sequence()
                        receiver.accept(frame)
                    }
                }
            } catch (_: CancellationException) {
            } catch (_: Exception) {
                if (!closed.get()) error = IOException("moq-lite audio receive failed")
            } finally { close() }
        }
    }

    fun isConnected(): Boolean = !closed.get()
    fun failure(): IOException? = error

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        scope.cancel()
        track.cancel()
        session.shutdown()
        client.cancel()
        track.close()
        broadcast.close()
        origin.close()
        session.close()
        client.close()
    }

    companion object {
        @JvmStatic
        @Throws(IOException::class)
        fun connect(endpoint: InetSocketAddress, fingerprint: ByteArray, token: ByteArray,
                    station: UUID, receiver: Consumer<OpusFrame>): MoqAudioClient {
            require(fingerprint.size == 32 && token.size == 32) { "Invalid audio bootstrap" }
            val client = MoqClient()
            var session: MoqSession? = null
            var origin: MoqOriginConsumer? = null
            var broadcast: MoqBroadcastConsumer? = null
            var track: MoqTrackConsumer? = null
            var stage = "connect"
            try {
                client.setBind(if (endpoint.address is java.net.Inet6Address) "[::]:0" else "0.0.0.0:0")
                client.setTlsFingerprints(listOf(HexFormat.of().formatHex(fingerprint)))
                client.setReconnect(false)
                client.setWebsocketEnabled(false)
                return runBlocking {
                    withTimeout(5000) {
                        val host = endpoint.address.hostAddress.let { if (it.contains(':')) "[$it]" else it }
                        session = client.connect("https://$host:${endpoint.port}/$station?cap=${HexFormat.of().formatHex(token)}")
                        stage = "broadcast"
                        origin = session.consume()
                        broadcast = origin.announcedBroadcast(station.toString()).use { it.available() }
                        stage = "track"
                        track = broadcast.subscribeTrack("opus", MoqSubscription(maxAgeUs = 500_000uL))
                        MoqAudioClient(client, session, origin, broadcast, track, receiver)
                    }
                }
            } catch (error: Exception) {
                track?.cancel()
                session?.shutdown()
                client.cancel()
                track?.close()
                broadcast?.close()
                origin?.close()
                session?.close()
                client.close()
                // Native errors may contain the requested URL, which carries a capability.
                throw IOException("moq-lite audio $stage failed: " + error.toString().replace(HexFormat.of().formatHex(token), "redacted"))
            }
        }
    }
}
