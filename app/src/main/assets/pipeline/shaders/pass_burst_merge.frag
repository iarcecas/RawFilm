#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uAccumTex;    // Running average rgb + cumulative weight a
uniform sampler2D uRefTex;      // Frame 0 demosaiced linear sRGB
uniform sampler2D uAltTex;      // Frame i demosaiced linear sRGB
uniform sampler2D uFlowTex;     // 16x12 GL_RG16F UV offset map (GL_LINEAR)
uniform vec2 uTexelSize;        // (1/W, 1/H)
uniform float uExposureScale;
uniform float uNoiseS;
uniform float uNoiseO;
uniform float uIso;

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

vec3 sampleScaled(sampler2D tex, vec2 uv, float scale) {
    return max(texture(tex, clamp(uv, vec2(0.0), vec2(1.0))).rgb * scale, vec3(0.0));
}

void main() {
    vec4 prev = texture(uAccumTex, vUv);
    vec2 duv = texture(uFlowTex, vUv).rg;
    vec2 altUv = vUv + duv;

    if (altUv.x < 0.0 || altUv.x > 1.0 || altUv.y < 0.0 || altUv.y > 1.0) {
        fragColor = vec4(max(prev.rgb, vec3(0.0)), max(prev.a, 1.0));
        return;
    }

    vec2 stepX = vec2(uTexelSize.x * 2.0, 0.0);
    vec2 stepY = vec2(0.0, uTexelSize.y * 2.0);

    vec3 refC = sampleScaled(uRefTex, vUv, 1.0);
    vec3 refMean5 = (
        refC +
        sampleScaled(uRefTex, vUv - stepX, 1.0) +
        sampleScaled(uRefTex, vUv + stepX, 1.0) +
        sampleScaled(uRefTex, vUv - stepY, 1.0) +
        sampleScaled(uRefTex, vUv + stepY, 1.0)
    ) * 0.2;

    vec3 altC = sampleScaled(uAltTex, altUv, uExposureScale);
    vec3 altMean5 = (
        altC +
        sampleScaled(uAltTex, altUv - stepX, uExposureScale) +
        sampleScaled(uAltTex, altUv + stepX, uExposureScale) +
        sampleScaled(uAltTex, altUv - stepY, uExposureScale) +
        sampleScaled(uAltTex, altUv + stepY, uExposureScale)
    ) * 0.2;

    vec3 refMeanSqrt = sqrt(max(refMean5, vec3(0.0)));
    vec3 altMeanSqrt = sqrt(max(altMean5, vec3(0.0)));
    vec3 refCSqrt = sqrt(max(refC, vec3(0.0)));
    vec3 altCSqrt = sqrt(max(altC, vec3(0.0)));

    vec3 diff = 0.75 * abs(refMeanSqrt - altMeanSqrt) + 0.25 * abs(refCSqrt - altCSqrt);

    float yRef = max(dot(refMean5, LUMA_709), 0.002);
    float fallbackIsoScale = max(uIso, 50.0) / 100.0;
    float sEff = (uNoiseS > 0.0) ? uNoiseS : (fallbackIsoScale * 3.5e-4);
    float oEff = (uNoiseO > 0.0) ? uNoiseO : (fallbackIsoScale * fallbackIsoScale * 1.2e-6);
    float varLin = max(sEff * yRef + oEff, 1e-6) * 2.5;
    float sigmaSqrt = clamp(sqrt(varLin) / (2.0 * sqrt(yRef)), 0.012, 0.16);
    float tau = max(sigmaSqrt * 2.8, 0.025);

    float m = length(diff) / tau;
    float m2 = m * m;
    float w = 1.0 / (1.0 + m2 * m2);

    float wPrev = max(prev.a, 1.0);
    float wNext = wPrev + w;
    vec3 avgNext = (prev.rgb * wPrev + altC * w) / max(wNext, 1e-5);

    fragColor = vec4(max(avgNext, vec3(0.0)), wNext);
}
