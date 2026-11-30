package radio.spacia.client.audio;

import java.nio.ByteBuffer;

/** Per-emitter PCM filter; geometry updates on the client thread, filtering on the sound thread. */
final class OcclusionFilter {
    private static final float LOW_PASS_ALPHA = (float)(1 - Math.exp(-2 * Math.PI * 1200 / 48000));
    private static final float FADE_STEP = 1f / 4800;
    private volatile Occlusion target = Occlusion.CLEAR;
    private float directGain = 1;
    private float muffledGain;
    private float filtered;
    private boolean initialized;

    void setOcclusion(Occlusion occlusion) { target = occlusion; }

    void process(ByteBuffer pcm) {
        Occlusion next = target;
        if (!initialized) {
            directGain = next.directGain();
            muffledGain = next.muffledGain();
            initialized = true;
        }
        if (directGain == 1 && muffledGain == 0 && next.equals(Occlusion.CLEAR)) {
            if (pcm.remaining() >= Short.BYTES) filtered = pcm.getShort(pcm.limit() - Short.BYTES);
            return;
        }
        for (int i = pcm.position(); i < pcm.limit(); i += Short.BYTES) {
            float sample = pcm.getShort(i);
            filtered += LOW_PASS_ALPHA * (sample - filtered);
            directGain = approach(directGain, next.directGain());
            muffledGain = approach(muffledGain, next.muffledGain());
            int result = Math.round(sample * directGain + filtered * muffledGain);
            pcm.putShort(i, (short)Math.clamp(result, Short.MIN_VALUE, Short.MAX_VALUE));
        }
    }

    private static float approach(float current, float target) {
        return current < target ? Math.min(target, current + FADE_STEP) : Math.max(target, current - FADE_STEP);
    }
}
