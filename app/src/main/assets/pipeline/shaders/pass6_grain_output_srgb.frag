#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform sampler2D uBaseTex;
uniform float uRecipeStrength;
uniform vec4 uFrameRect;      // (left, top, right, bottom) in top-down [0, 1] viewport coords
uniform vec4 uSensorCropRect; // (u0, v0, u1, v1) in [0, 1] sensor coords
uniform int uRotationCw;
uniform int uMirrorHorizontal;
uniform int uFlipOutputY;     // 0=screen display, 1=offscreen glReadPixels -> top-down Bitmap
uniform int uShowZebra;
uniform float uTimeSec;
uniform int uApplyGrainVignette;
uniform float uGrainStrength;
uniform float uGrainSize;
uniform float uVignette;

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

vec3 linearToSrgb(vec3 linearColor) {
    vec3 c = clamp(linearColor, 0.0, 1.0);
    vec3 lo = c * 12.92;
    vec3 hi = 1.055 * pow(max(c, vec3(0.0)), vec3(1.0 / 2.4)) - 0.055;
    return mix(lo, hi, step(vec3(0.0031308), c));
}

// Integer-free Dave Hoskins hash12 to avoid Adreno trigonometric banding artifacts.
float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

void main() {
    // For screen display, flip Y so (0,0) is top-left; for offscreen glReadPixels -> Bitmap, keep Y=0 top.
    vec2 screenUv = (uFlipOutputY == 1) ? vec2(vUv.x, vUv.y) : vec2(vUv.x, 1.0 - vUv.y);

    if (screenUv.x < uFrameRect.x || screenUv.x > uFrameRect.z ||
        screenUv.y < uFrameRect.y || screenUv.y > uFrameRect.w) {
        // True-black chrome background (#0D0D0F).
        fragColor = vec4(0.05098, 0.05098, 0.05882, 1.0);
        return;
    }

    vec2 frameSize = max(uFrameRect.zw - uFrameRect.xy, vec2(0.0001));
    vec2 fitUv = (screenUv - uFrameRect.xy) / frameSize;
    vec2 centeredUv = fitUv;

    if (uMirrorHorizontal == 1) {
        fitUv.x = 1.0 - fitUv.x;
    }

    // Un-rotate upright screen coordinates back to sensor crop coordinates.
    vec2 cropLocalUv;
    if (uRotationCw == 90) {
        cropLocalUv = vec2(fitUv.y, 1.0 - fitUv.x);
    } else if (uRotationCw == 180) {
        cropLocalUv = vec2(1.0 - fitUv.x, 1.0 - fitUv.y);
    } else if (uRotationCw == 270) {
        cropLocalUv = vec2(1.0 - fitUv.y, fitUv.x);
    } else {
        cropLocalUv = fitUv;
    }

    vec2 sensorUv = mix(uSensorCropRect.xy, uSensorCropRect.zw, cropLocalUv);
    vec3 recipeRgb = max(texture(uInputTex, sensorUv).rgb, vec3(0.0));
    float strength = clamp(uRecipeStrength, 0.0, 1.0);
    vec3 linearRgb = (strength < 0.999)
        ? mix(max(texture(uBaseTex, sensorUv).rgb, vec3(0.0)), recipeRgb, strength)
        : recipeRgb;

    float scaledVignette = uVignette * strength;
    if (uApplyGrainVignette == 1 && scaledVignette > 0.001) {
        vec2 vPos = (centeredUv - 0.5) * 2.0;
        float r2 = dot(vPos, vPos);
        float vig = 1.0 - clamp(scaledVignette, 0.0, 1.0) * 0.55 * smoothstep(0.25, 1.9, r2);
        linearRgb *= max(vig, 0.0);
    }

    vec3 srgb = linearToSrgb(linearRgb);

    float scaledGrain = uGrainStrength * strength;
    if (uApplyGrainVignette == 1 && scaledGrain > 0.001) {
        float grainFreq = mix(1.25, 0.48, clamp(uGrainSize, 0.0, 1.0));
        vec2 gUv = cropLocalUv * vec2(1200.0, 900.0) * grainFreq;
        float fine = hash12(floor(gUv)) - 0.5;
        float coarse = valueNoise(gUv * 0.45) - 0.5;
        float grain = fine * 0.60 + coarse * 0.40;

        float luma = dot(srgb, LUMA_709);
        float env = smoothstep(0.02, 0.22, luma) * (1.0 - smoothstep(0.75, 0.99, luma));
        srgb = clamp(srgb + vec3(grain * scaledGrain * 0.16 * env), 0.0, 1.0);
    }

    if (uShowZebra == 1) {
        float peak = max(linearRgb.r, max(linearRgb.g, linearRgb.b));
        if (peak >= 0.96) {
            float stripe = sin((gl_FragCoord.x + gl_FragCoord.y) * 0.42 - uTimeSec * 4.5);
            if (stripe > 0.35) {
                srgb = mix(srgb, vec3(0.898, 0.663, 0.322), 0.78); // warm amber #E5A952
            } else {
                srgb *= 0.62;
            }
        }
    }

    fragColor = vec4(srgb, 1.0);
}
