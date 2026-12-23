#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform vec2 uTexelSize;
uniform float uClarity;   // -5..+5 (midtone micro-contrast / negative bloom)
uniform float uSharpness; // -4..+4 (edge unsharp mask)

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

vec3 sampleClamped(vec2 uv) {
    return max(texture(uInputTex, clamp(uv, vec2(0.0), vec2(1.0))).rgb, vec3(0.0));
}

void main() {
    vec3 center = sampleClamped(vUv);

    // 5-tap radius-1px unsharp mask for crispness (+)/softening (-)
    vec3 sharp = center;
    if (abs(uSharpness) >= 0.01) {
        vec3 n = sampleClamped(vUv + vec2(0.0, -uTexelSize.y));
        vec3 s = sampleClamped(vUv + vec2(0.0,  uTexelSize.y));
        vec3 w = sampleClamped(vUv + vec2(-uTexelSize.x, 0.0));
        vec3 e = sampleClamped(vUv + vec2( uTexelSize.x, 0.0));
        vec3 blur1 = (center * 2.0 + n + s + w + e) / 6.0;
        sharp = max(center + (center - blur1) * (uSharpness * 0.11), vec3(0.0));
    }

    vec3 outRgb = sharp;
    if (abs(uClarity) >= 0.01) {
        // 13-tap UV-scaled wide blur (~0.004 & 0.008 UV) for consistent midtone clarity across resolutions
        vec2 r1 = vec2(0.004, 0.004);
        vec2 r2 = vec2(0.008, 0.008);
        vec3 wide = center * 2.0;
        float wSum = 2.0;

        wide += sampleClamped(vUv + vec2(-r1.x, 0.0));
        wide += sampleClamped(vUv + vec2( r1.x, 0.0));
        wide += sampleClamped(vUv + vec2(0.0, -r1.y));
        wide += sampleClamped(vUv + vec2(0.0,  r1.y));
        wSum += 4.0;

        wide += sampleClamped(vUv + vec2(-r1.x, -r1.y)) * 0.75;
        wide += sampleClamped(vUv + vec2( r1.x, -r1.y)) * 0.75;
        wide += sampleClamped(vUv + vec2(-r1.x,  r1.y)) * 0.75;
        wide += sampleClamped(vUv + vec2( r1.x,  r1.y)) * 0.75;
        wSum += 3.0;

        wide += sampleClamped(vUv + vec2(-r2.x, 0.0)) * 0.5;
        wide += sampleClamped(vUv + vec2( r2.x, 0.0)) * 0.5;
        wide += sampleClamped(vUv + vec2(0.0, -r2.y)) * 0.5;
        wide += sampleClamped(vUv + vec2(0.0,  r2.y)) * 0.5;
        wSum += 2.0;

        wide /= wSum;

        float y = clamp(dot(sharp, LUMA_709), 0.0, 1.0);
        float midMask = clamp(4.0 * y * (1.0 - y), 0.0, 1.0);
        outRgb = max(sharp + (sharp - wide) * (uClarity * 0.14 * midMask), vec3(0.0));

        // Dreamy halation-like bloom on bright highlights when clarity is negative
        if (uClarity < 0.0) {
            float wideY = dot(wide, LUMA_709);
            float bloomMask = smoothstep(0.55, 0.98, wideY);
            float bloomStrength = clamp((-uClarity / 5.0) * 0.24 * bloomMask, 0.0, 0.35);
            outRgb = max(mix(outRgb, wide, bloomStrength), vec3(0.0));
        }
    }

    fragColor = vec4(outRgb, 1.0);
}
