#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform float uSaturation;    // -1..+1
uniform float uChromaRolloff; // 0..1
uniform int uColorProfile;    // 0=classic_chrome, 1=classic_negative, 2=neutral

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

float computeHueDegrees(vec3 c, float cMax, float delta) {
    if (delta < 1e-4) return 0.0;
    float h;
    if (cMax == c.r) {
        h = mod((c.g - c.b) / delta, 6.0);
    } else if (cMax == c.g) {
        h = (c.b - c.r) / delta + 2.0;
    } else {
        h = (c.r - c.g) / delta + 4.0;
    }
    return mod(h * 60.0 + 360.0, 360.0);
}

float hueMask(float hue, float center, float halfWidth) {
    float d = abs(hue - center);
    d = min(d, 360.0 - d);
    return 1.0 - smoothstep(halfWidth * 0.35, halfWidth, d);
}

void main() {
    vec3 rgb = max(texture(uInputTex, vUv).rgb, vec3(0.0));

    // Global saturation adjustment
    float y = dot(rgb, LUMA_709);
    rgb = max(mix(vec3(y), rgb, 1.0 + uSaturation), vec3(0.0));

    // Selective high-chroma compression + Color Chrome-style density darkening
    float cMax = max(rgb.r, max(rgb.g, rgb.b));
    float cMin = min(rgb.r, min(rgb.g, rgb.b));
    float delta = cMax - cMin;
    float chroma = delta / max(cMax, 1e-4);
    float highChroma = smoothstep(0.25, 0.95, chroma);

    float ySat = dot(rgb, LUMA_709);
    float chromaScale = 1.0 - uChromaRolloff * 0.25 * highChroma;
    float density = 1.0 - uChromaRolloff * 0.28 * highChroma;
    rgb = max(mix(vec3(ySat), rgb, chromaScale) * density, vec3(0.0));

    if (uColorProfile != 2) {
        float cMaxP = max(rgb.r, max(rgb.g, rgb.b));
        float cMinP = min(rgb.r, min(rgb.g, rgb.b));
        float deltaP = cMaxP - cMinP;
        float satGate = smoothstep(0.05, 0.28, deltaP / max(cMaxP, 1e-4));
        float hue = computeHueDegrees(rgb, cMaxP, deltaP);
        float yP = dot(rgb, LUMA_709);

        if (uColorProfile == 0) {
            // Classic Chrome: muted olive greens, rich crimson/skin, deepened cool blues
            float greenW = hueMask(hue, 122.0, 48.0) * satGate;
            float redW = hueMask(hue, 14.0, 34.0) * satGate;
            float blueW = hueMask(hue, 212.0, 44.0) * satGate;

            rgb = mix(rgb, mix(vec3(yP), rgb, 0.78) * vec3(1.03, 0.97, 0.92), greenW * 0.75);
            rgb = mix(rgb, mix(vec3(yP), rgb, 1.08) * vec3(1.03, 0.98, 0.96), redW * 0.45);
            rgb = mix(rgb, mix(vec3(yP), rgb, 0.92) * vec3(0.93, 0.98, 0.98), blueW * 0.55);

            float shadowMask = 1.0 - smoothstep(0.0, 0.35, yP);
            float highMidMask = smoothstep(0.25, 0.78, yP) * (1.0 - smoothstep(0.85, 1.0, yP));
            vec3 coolShadowBias = vec3(-0.008, 0.002, 0.010);
            vec3 warmMidBias = vec3(0.014, 0.004, -0.012);
            rgb = max(rgb + uChromaRolloff * (coolShadowBias * shadowMask + warmMidBias * highMidMask), vec3(0.0));
        } else if (uColorProfile == 1) {
            // Classic Negative: deep cyan-teal blues, warm punchy reds/oranges/golds, earthy muted greens
            float greenW = hueMask(hue, 125.0, 52.0) * satGate;
            float redOrangeW = hueMask(hue, 20.0, 40.0) * satGate;
            float blueCyanW = hueMask(hue, 216.0, 48.0) * satGate;

            rgb = mix(rgb, mix(vec3(yP), rgb, 0.58) * vec3(1.06, 0.94, 0.86), greenW * 0.85);
            rgb = mix(rgb, mix(vec3(yP), rgb, 1.18) * vec3(1.06, 0.99, 0.90), redOrangeW * 0.65);
            rgb = mix(rgb, mix(vec3(yP), rgb, 1.10) * vec3(0.80, 0.96, 1.02) * 0.90, blueCyanW * 0.80);

            float shadowMask = 1.0 - smoothstep(0.0, 0.40, yP);
            float highMask = smoothstep(0.32, 0.88, yP);
            float splitWeight = max(uChromaRolloff, 0.25);
            vec3 coolShadowBias = vec3(-0.016, 0.005, 0.014);
            vec3 warmHighBias = vec3(0.022, 0.008, -0.018);
            rgb = max(rgb + splitWeight * (coolShadowBias * shadowMask + warmHighBias * highMask), vec3(0.0));
        }
    }

    fragColor = vec4(max(rgb, vec3(0.0)), 1.0);
}
