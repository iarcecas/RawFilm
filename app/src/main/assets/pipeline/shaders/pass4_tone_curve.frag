#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform float uHighlightTone; // -2..+4
uniform float uShadowTone;    // -2..+4

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

float applyQuarticTone(float p) {
    float s = clamp(p * 2.0, 0.0, 1.0);
    float shadowBump = 16.0 * s * s * (1.0 - s) * (1.0 - s);
    float h = clamp((p - 0.5) * 2.0, 0.0, 1.0);
    float highlightBump = 16.0 * h * h * (1.0 - h) * (1.0 - h);
    float adjusted = p - uShadowTone * 0.032 * shadowBump + uHighlightTone * 0.032 * highlightBump;
    return clamp(adjusted, 0.0, 1.0);
}

void main() {
    vec3 rgb = max(texture(uInputTex, vUv).rgb, vec3(0.0));
    vec3 clamped = clamp(rgb, 0.0, 1.0);

    // Per-channel perceptual curve (35%)
    vec3 pCh = pow(max(clamped, vec3(0.0)), vec3(1.0 / 2.2));
    vec3 pChCurved = vec3(
        applyQuarticTone(pCh.r),
        applyQuarticTone(pCh.g),
        applyQuarticTone(pCh.b)
    );
    vec3 linCh = pow(max(pChCurved, vec3(0.0)), vec3(2.2));

    // Luminance-preserving perceptual curve (65%)
    float luma = max(dot(clamped, LUMA_709), 0.0);
    float pLuma = pow(luma, 1.0 / 2.2);
    float linLumaOut = pow(max(applyQuarticTone(pLuma), 0.0), 2.2);
    vec3 linLumaScaled = clamped * (linLumaOut / max(luma, 1e-5));

    vec3 outRgb = max(mix(linCh, linLumaScaled, 0.65), vec3(0.0));
    fragColor = vec4(outRgb, 1.0);
}
