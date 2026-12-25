package net.craftproxy.mod.client.voice;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;
import net.craftproxy.mod.client.chat.CallGrant;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * One voice call: talks to the voice relay over UDP, sends the microphone as Opus (only while the
 * player speaks, voice activation) and plays every other member through its own OpenAL stream.
 * Audio is encrypted with AES-GCM under the call's key, so the relay only forwards opaque bytes.
 * <p>
 * Threads: microphone (encode + send), receiver (decrypt + decode), one audio thread for all OpenAL
 * work and the timer (ping, hello, stream upkeep).
 */
public final class CallSession implements AutoCloseable {
    public enum State {CONNECTING, CONNECTED, RECONNECTING, FAILED, ENDED}

    public static final int RATE = 48000;
    /** 20 ms */
    public static final int FRAME = 960;
    private static final byte HELLO = 1, WELCOME = 2, REJECT = 3, AUDIO = 4, AUDIO_FROM = 5, PING = 6, PONG = 7, BYE = 8;
    /** Voice activation keeps sending this long after the level dropped below the threshold. */
    private static final long VOICE_HOLD_MS = 400;
    /** Frames waiting in OpenAL before a stopped stream starts again (absorbs network jitter). */
    private static final int PREBUFFER = 3;
    /** More frames queued than this and new ones are dropped: latency stays low. */
    private static final int MAX_QUEUED = 12;
    /** Tokens last two minutes; a fresh one is fetched before reconnecting with an older one. */
    private static final long TOKEN_REFRESH_MS = 90_000;

    private final Supplier<CompletableFuture<CallGrant>> renew;
    private final DatagramSocket socket;
    private final ScheduledExecutorService timer;
    private final ScheduledExecutorService audio;
    private final Thread receiver;
    private final Map<Integer, Peer> peers = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final int salt;

    private volatile CallGrant grant;
    private volatile long grantAt;
    private volatile InetSocketAddress relay;
    private volatile SecretKeySpec key;
    private volatile State state = State.CONNECTING;
    private volatile String failure;
    private volatile Set<Integer> members = Set.of();
    private volatile long lastPong;
    private volatile int pingMs = -1;
    private volatile boolean renewing;
    private volatile boolean muted;
    private volatile boolean deafened;
    private volatile long lastVoiceAt;
    private volatile long holdUntil;
    private final VoiceProcessor processor = new VoiceProcessor(RATE);
    private volatile String micError;
    private volatile Runnable onMembersChanged = () -> {
    };
    private MicCapture mic;
    private final OpusEncoder encoder;
    private final Cipher encryptCipher;
    private final Cipher decryptCipher;
    private final byte[] opusOut = new byte[1275];
    private int sequence;
    private long counter;

    /** One remote member: decoder (receiver thread) and OpenAL stream (audio thread). */
    private static final class Peer {
        final int id;
        final OpusDecoder decoder;
        int lastSeq = -1;
        volatile long lastVoiceAt;
        volatile float volume = 1.0F;
        int source;
        final ArrayDeque<Integer> freeBuffers = new ArrayDeque<>();
        long lastFrameAt;

        Peer(int id) throws IOException {
            this.id = id;
            try {
                this.decoder = new OpusDecoder(RATE, 1);
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
    }

    private CallSession(CallGrant grant, Supplier<CompletableFuture<CallGrant>> renew) throws IOException {
        this.renew = renew;
        this.salt = random.nextInt();
        try {
            this.encoder = new OpusEncoder(RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
            encoder.setBitrate(64000);
            encoder.setComplexity(10);
            encoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
            encoder.setUseInbandFEC(true);
            encoder.setPacketLossPercent(5);
            this.encryptCipher = Cipher.getInstance("AES/GCM/NoPadding");
            this.decryptCipher = Cipher.getInstance("AES/GCM/NoPadding");
        } catch (Exception e) {
            throw new IOException("Audio setup failed", e);
        }
        this.socket = new DatagramSocket();
        socket.setSoTimeout(1000);
        apply(grant);
        this.timer = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "CraftProxy Call"));
        this.audio = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "CraftProxy Call Audio"));
        this.receiver = daemon(this::receive, "CraftProxy Call Receiver");
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    /** Connects to the relay of {@code grant} (blocking DNS lookup: call off the render thread). */
    public static CallSession connect(CallGrant grant, Supplier<CompletableFuture<CallGrant>> renew) throws IOException {
        CallSession session = new CallSession(grant, renew);
        session.receiver.start();
        session.timer.scheduleAtFixedRate(session::keepAlive, 0, 1000, TimeUnit.MILLISECONDS);
        session.audio.scheduleAtFixedRate(session::upkeep, 40, 40, TimeUnit.MILLISECONDS);
        return session;
    }

    private void apply(CallGrant grant) {
        this.grant = grant;
        this.grantAt = System.currentTimeMillis();
        this.key = new SecretKeySpec(grant.secret(), "AES");
        InetSocketAddress address = new InetSocketAddress(grant.host(), grant.port());
        if (address.isUnresolved()) {
            fail("relay_unreachable");
            return;
        }
        this.relay = address;
    }

    // --- Public state for the UI ---

    public int key() {
        return grant.key();
    }

    public int myUserId() {
        return grant.userId();
    }

    public State state() {
        return state;
    }

    /** Translation key suffix of why the call failed, or {@code null}. */
    public String failure() {
        return failure;
    }

    public String micError() {
        return micError;
    }

    /** User ids in the call as the relay reported them last (the local player included). */
    public Set<Integer> members() {
        return members;
    }

    public int pingMs() {
        return pingMs;
    }

    public boolean speaking(int userId) {
        long now = System.currentTimeMillis();
        if (userId == grant.userId()) return now - lastVoiceAt < 250;
        Peer peer = peers.get(userId);
        return peer != null && now - peer.lastVoiceAt < 250;
    }

    public boolean muted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    public boolean deafened() {
        return deafened;
    }

    public void setDeafened(boolean deafened) {
        this.deafened = deafened;
    }

    public float volume(int userId) {
        Peer peer = peers.get(userId);
        return peer == null ? 1.0F : peer.volume;
    }

    public void setVolume(int userId, float volume) {
        Peer peer = peers.get(userId);
        if (peer != null) peer.volume = Math.max(0.0F, Math.min(2.0F, volume));
    }

    /** Called on the timer thread whenever someone joined or left. */
    public void onMembersChanged(Runnable listener) {
        this.onMembersChanged = listener == null ? () -> {
        } : listener;
    }

    // --- Network ---

    private void send(byte[] data, int length) {
        InetSocketAddress target = relay;
        if (target == null || socket.isClosed()) return;
        try {
            socket.send(new DatagramPacket(data, length, target));
        } catch (IOException ignored) {
        }
    }

    private void sendHello() {
        byte[] token = grant.token().getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        ByteBuffer packet = ByteBuffer.allocate(3 + token.length);
        packet.put(HELLO).putShort((short) token.length).put(token);
        send(packet.array(), packet.position());
    }

    /** Every second: (re)join while not connected, ping while connected. */
    private void keepAlive() {
        if (state == State.ENDED || state == State.FAILED) return;
        long now = System.currentTimeMillis();
        if (state == State.CONNECTED && now - lastPong > 4000) state = State.RECONNECTING;
        if (state == State.CONNECTED) {
            ByteBuffer ping = ByteBuffer.allocate(9).put(PING).putLong(now);
            send(ping.array(), 9);
            return;
        }
        if (now - grantAt > TOKEN_REFRESH_MS) {
            renewGrant();
            return;
        }
        sendHello();
    }

    private void renewGrant() {
        if (renewing) return;
        renewing = true;
        renew.get().whenComplete((fresh, error) -> {
            renewing = false;
            if (error != null || fresh == null) {
                // Keep trying on the next ticks; the relay may just be briefly away.
                grantAt = System.currentTimeMillis() - TOKEN_REFRESH_MS + 5000;
                return;
            }
            apply(fresh);
            sendHello();
        });
    }

    private void receive() {
        byte[] buffer = new byte[1500];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        short[] pcm = new short[FRAME];
        while (state != State.ENDED && !socket.isClosed()) {
            try {
                packet.setLength(buffer.length);
                socket.receive(packet);
                if (!packet.getSocketAddress().equals(relay)) continue;
                handle(buffer, packet.getLength(), pcm);
            } catch (SocketTimeoutException ignored) {
            } catch (SocketException e) {
                return;
            } catch (Exception e) {
                System.out.println("[CraftProxy] Call packet failed: " + e);
            }
        }
    }

    private void handle(byte[] data, int length, short[] pcm) throws Exception {
        if (length < 1) return;
        ByteBuffer in = ByteBuffer.wrap(data, 0, length);
        switch (in.get()) {
            case WELCOME -> {
                lastPong = System.currentTimeMillis();
                if (state != State.CONNECTED) {
                    state = State.CONNECTED;
                    startMic();
                }
            }
            case REJECT -> {
                int reason = length > 1 ? in.get() : 0;
                if (reason == 2) grantAt = 0; // expired: fetch a fresh token on the next tick
                else fail(reason == 3 ? "call_full" : reason == 4 ? "relay_full" : "rejected");
            }
            case PONG -> {
                if (length < 10) return;
                long sent = in.getLong();
                int count = in.get() & 0xFF;
                Set<Integer> ids = new HashSet<>();
                for (int i = 0; i < count && in.remaining() >= 4; i++) ids.add(in.getInt());
                long now = System.currentTimeMillis();
                lastPong = now;
                pingMs = (int) (now - sent);
                if (!ids.equals(members)) {
                    members = Set.copyOf(ids);
                    audio.execute(this::dropGonePeers);
                    onMembersChanged.run();
                }
            }
            case AUDIO_FROM -> {
                if (length < 5 + 12 + 16 + 2) return;
                int from = in.getInt();
                byte[] nonce = new byte[12];
                in.get(nonce);
                Peer peer = peers.get(from);
                if (peer == null) {
                    peer = new Peer(from);
                    peers.put(from, peer);
                }
                decryptCipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
                decryptCipher.updateAAD(ByteBuffer.allocate(4).putInt(from).array());
                byte[] plain;
                try {
                    plain = decryptCipher.doFinal(data, 17, length - 17);
                } catch (javax.crypto.AEADBadTagException e) {
                    return; // not from a member of this call
                }
                if (plain.length < 3) return;
                int seq = ((plain[0] & 0xFF) << 8) | (plain[1] & 0xFF);
                decodeInto(peer, seq, plain, pcm);
            }
            default -> {
            }
        }
    }

    /** Decodes one packet (with loss concealment for a few missing ones) and hands the PCM to OpenAL. */
    private void decodeInto(Peer peer, int seq, byte[] plain, short[] pcm) throws Exception {
        int gap = peer.lastSeq < 0 ? 1 : (seq - peer.lastSeq) & 0xFFFF;
        if (gap == 0 || gap > 0x8000) return; // duplicate or late
        if (gap > 1 && gap <= 4) {
            for (int i = 1; i < gap; i++) {
                int n = peer.decoder.decode(null, 0, 0, pcm, 0, FRAME, false);
                if (n > 0) queue(peer, pcm.clone(), n);
            }
        }
        peer.lastSeq = seq;
        int n = peer.decoder.decode(plain, 2, plain.length - 2, pcm, 0, FRAME, false);
        if (n > 0) {
            peer.lastVoiceAt = System.currentTimeMillis();
            queue(peer, pcm.clone(), n);
        }
    }

    // --- Microphone: voice activation, encode, encrypt, send ---

    private void startMic() {
        if (mic != null) return;
        try {
            mic = MicCapture.stream(RATE, FRAME, this::onFrame);
            micError = null;
        } catch (IOException e) {
            micError = "mic_unavailable";
        }
    }

    private void onFrame(short[] pcm) {
        if (state != State.CONNECTED || muted || deafened) return;
        int peak = 0;
        for (short s : pcm) peak = Math.max(peak, Math.abs((int) s));
        long now = System.currentTimeMillis();
        boolean loud = VoiceSettings.passes(peak);
        if (loud) holdUntil = now + VOICE_HOLD_MS;
        processor.process(pcm, loud);
        if (now >= holdUntil) return;
        lastVoiceAt = now;
        try {
            int n = encoder.encode(pcm, 0, FRAME, opusOut, 0, opusOut.length);
            if (n <= 0) return;
            byte[] plain = new byte[2 + n];
            plain[0] = (byte) (sequence >> 8);
            plain[1] = (byte) sequence;
            sequence = (sequence + 1) & 0xFFFF;
            System.arraycopy(opusOut, 0, plain, 2, n);
            byte[] nonce = ByteBuffer.allocate(12).putInt(salt).putLong(counter++).array();
            encryptCipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            encryptCipher.updateAAD(ByteBuffer.allocate(4).putInt(grant.userId()).array());
            byte[] sealed = encryptCipher.doFinal(plain);
            ByteBuffer packet = ByteBuffer.allocate(1 + 12 + sealed.length);
            packet.put(AUDIO).put(nonce).put(sealed);
            send(packet.array(), packet.position());
        } catch (Exception e) {
            System.out.println("[CraftProxy] Encoding failed: " + e);
        }
    }

    /** Microphone level 0..1 for the UI. */
    public float micLevel() {
        MicCapture m = mic;
        return m == null ? 0.0F : m.level();
    }

    // --- Playback (audio thread) ---

    private void queue(Peer peer, short[] pcm, int samples) {
        try {
            audio.execute(() -> play(peer, pcm, samples));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
        }
    }

    private ShortBuffer playBuffer;

    private void play(Peer peer, short[] pcm, int samples) {
        if (state == State.ENDED) return;
        try {
            if (peer.source == 0 || !AL10.alIsSource(peer.source)) {
                AL10.alGetError();
                peer.source = AL10.alGenSources();
                peer.freeBuffers.clear();
                if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                    peer.source = 0;
                    return;
                }
                AL10.alSourcei(peer.source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
                AL10.alSource3f(peer.source, AL10.AL_POSITION, 0, 0, 0);
            }
            int source = peer.source;
            reclaim(peer);
            int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
            if (queued >= MAX_QUEUED) return;
            int buffer = peer.freeBuffers.isEmpty() ? AL10.alGenBuffers() : peer.freeBuffers.pop();
            if (playBuffer == null) playBuffer = BufferUtils.createShortBuffer(FRAME);
            float boost = peer.volume;
            if (boost > 1.0F) {
                for (int i = 0; i < samples; i++) pcm[i] = (short) Math.round(VoiceProcessor.limit(pcm[i] * boost));
            }
            playBuffer.clear();
            playBuffer.put(pcm, 0, samples).flip();
            AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, playBuffer, RATE);
            AL10.alSourceQueueBuffers(source, buffer);
            AL10.alSourcef(source, AL10.AL_GAIN, gain(peer));
            peer.lastFrameAt = System.currentTimeMillis();
            if (AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING && queued + 1 >= PREBUFFER) {
                AL10.alSourcePlay(source);
            }
        } catch (Throwable e) {
            peer.source = 0;
            if (!loggedPlayError) {
                loggedPlayError = true;
                System.out.println("[CraftProxy] Call playback failed: " + e);
            }
        }
    }

    /**
     * Takes back played buffers. A source that ran dry is STOPPED, and a stopped source reports every
     * buffer queued on it as processed, new ones too: without the rewind to INITIAL the prebuffer would
     * never fill again and the peer would stay silent after the first sentence.
     */
    private static void reclaim(Peer peer) {
        boolean stopped = AL10.alGetSourcei(peer.source, AL10.AL_SOURCE_STATE) == AL10.AL_STOPPED;
        int processed = AL10.alGetSourcei(peer.source, AL10.AL_BUFFERS_PROCESSED);
        while (processed-- > 0) peer.freeBuffers.push(AL10.alSourceUnqueueBuffers(peer.source));
        if (stopped) AL10.alSourceRewind(peer.source);
    }

    private float gain(Peer peer) {
        if (deafened) return 0.0F;
        float voice;
        try {
            voice = Minecraft.getInstance().options.getSoundSourceVolume(SoundSource.VOICE);
        } catch (Throwable e) {
            voice = 1.0F;
        }
        return voice * Math.min(1.0F, peer.volume);
    }

    /** Starts streams whose last frames would otherwise wait for a prebuffer that never fills. */
    private void upkeep() {
        long now = System.currentTimeMillis();
        for (Peer peer : peers.values()) {
            if (peer.source == 0) continue;
            try {
                if (!AL10.alIsSource(peer.source)) {
                    peer.source = 0;
                    continue;
                }
                AL10.alSourcef(peer.source, AL10.AL_GAIN, gain(peer));
                reclaim(peer);
                if (AL10.alGetSourcei(peer.source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING
                        && AL10.alGetSourcei(peer.source, AL10.AL_BUFFERS_QUEUED) > AL10.alGetSourcei(peer.source, AL10.AL_BUFFERS_PROCESSED)
                        && now - peer.lastFrameAt >= 60) {
                    AL10.alSourcePlay(peer.source);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void dropGonePeers() {
        Set<Integer> current = members;
        for (Peer peer : List.copyOf(peers.values())) {
            if (!current.contains(peer.id)) {
                release(peer);
                peers.remove(peer.id);
            }
        }
    }

    private static void release(Peer peer) {
        try {
            if (peer.source != 0 && AL10.alIsSource(peer.source)) {
                AL10.alSourceStop(peer.source);
                reclaim(peer);
                AL10.alDeleteSources(peer.source);
            }
            for (int buffer : peer.freeBuffers) AL10.alDeleteBuffers(buffer);
        } catch (Throwable ignored) {
        }
        peer.freeBuffers.clear();
        peer.source = 0;
    }

    private void fail(String reason) {
        failure = reason;
        state = State.FAILED;
    }

    /**
     * Lets the audio thread use Minecraft's OpenAL context. LWJGL keeps AL capabilities per thread,
     * so the render thread hands its own over (call this on the render thread).
     */
    public void attachOpenAl() {
        //? if >=1.13 {
        org.lwjgl.openal.ALCapabilities caps = org.lwjgl.openal.AL.getCapabilities();
        audio.execute(() -> org.lwjgl.openal.AL.setCurrentThread(caps));
        //?}
    }

    private boolean loggedPlayError;

    /** Leaves the call. */
    @Override
    public void close() {
        if (state != State.FAILED) state = State.ENDED;
        byte[] bye = {BYE};
        send(bye, 1);
        if (mic != null) mic.close();
        timer.shutdownNow();
        audio.execute(() -> {
            for (Peer peer : peers.values()) release(peer);
            peers.clear();
        });
        audio.shutdown();
        socket.close();
    }
}
