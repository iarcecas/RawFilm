#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform vec2 uTexelSize;
uniform float uNoiseReduction; // 0..10 (0 skips pass on host)

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

vec3 linearToPerceptual(vec3 rgb) {
    return sqrt(max(rgb, vec3(0.0)));
}

vec3 perceptualToLinear(vec3 p) {
    vec3 clamped = max(p, vec3(0.0));
    return clamped * clamped;
}

vec3 rgbToYCbCr(vec3 c) {
    float y = dot(c, LUMA_709);
    float cb = (c.b - y) * 0.53895;
    float cr = (c.r - y) * 0.63500;
    return vec3(y, cb, cr);
}

vec3 yCbCrToRgb(vec3 ycc) {
    float r = ycc.x + 1.5748 * ycc.z;
    float b = ycc.x + 1.8556 * ycc.y;
    float g = (ycc.x - 0.2126 * r - 0.0722 * b) / 0.7152;
    return max(vec3(r, g, b), vec3(0.0));
}

void accumulateTap(
    vec2 offsetPx,
    float spatialW,
    vec3 centerYcc,
    float invTwoSigmaY2,
    float invTwoSigmaC2,
    inout float sumY,
    inout float wSumY,
    inout vec2 sumC,
    inout float wSumC
) {
    vec3 sLinear = max(texture(uInputTex, clamp(vUv + offsetPx * uTexelSize, vec2(0.0), vec2(1.0))).rgb, vec3(0.0));
    vec3 sYcc = rgbToYCbCr(linearToPerceptual(sLinear));
    float dy = sYcc.x - centerYcc.x;
    vec2 dc = sYcc.yz - centerYcc.yz;
    float d2c = dot(dc, dc);

    float wy = spatialW * exp(-(dy * dy) * invTwoSigmaY2);
    float wc = spatialW * exp(-(d2c * invTwoSigmaC2 + (dy * dy) * invTwoSigmaY2 * 0.25));

    sumY += sYcc.x * wy;
    wSumY += wy;
    sumC += sYcc.yz * wc;
    wSumC += wc;
}

void main() {
    vec3 centerLinear = max(texture(uInputTex, vUv).rgb, vec3(0.0));
    float nrNorm = clamp(uNoiseReduction / 10.0, 0.0, 1.0);
    if (nrNorm <= 0.001) {
        fragColor = vec4(centerLinear, 1.0);
        return;
    }

    vec3 centerYcc = rgbToYCbCr(linearToPerceptual(centerLinear));
    float sigmaY = mix(0.008, 0.085, nrNorm);
    float sigmaC = mix(0.03, 0.24, nrNorm);
    float invTwoSigmaY2 = 0.5 / max(sigmaY * sigmaY, 1e-6);
    float invTwoSigmaC2 = 0.5 / max(sigmaC * sigmaC, 1e-6);

    float sumY = centerYcc.x;
    float wSumY = 1.0;
    vec2 sumC = centerYcc.yz;
    float wSumC = 1.0;

    // 13-tap radius-2 diamond bilateral filter (center + 12 symmetric taps)
    accumulateTap(vec2(-1.0,  0.0), 0.85, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 1.0,  0.0), 0.85, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 0.0, -1.0), 0.85, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 0.0,  1.0), 0.85, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);

    accumulateTap(vec2(-1.0, -1.0), 0.65, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 1.0, -1.0), 0.65, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2(-1.0,  1.0), 0.65, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 1.0,  1.0), 0.65, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);

    accumulateTap(vec2(-2.0,  0.0), 0.45, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 2.0,  0.0), 0.45, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 0.0, -2.0), 0.45, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);
    accumulateTap(vec2( 0.0,  2.0), 0.45, centerYcc, invTwoSigmaY2, invTwoSigmaC2, sumY, wSumY, sumC, wSumC);

    vec3 outYcc = vec3(sumY / max(wSumY, 1e-5), sumC / max(wSumC, 1e-5));
    vec3 outLinear = perceptualToLinear(yCbCrToRgb(outYcc));
    fragColor = vec4(outLinear, 1.0);
}
