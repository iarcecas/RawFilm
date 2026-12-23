#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform float uExposureBiasEv;
uniform float uWbRedShift;   // -9..+9 (Fujifilm R axis)
uniform float uWbBlueShift;  // -9..+9 (Fujifilm B axis)
uniform float uTargetKelvin; // 0 = Auto WB; >100 = locked Kelvin temperature
uniform float uSceneKelvin;  // Estimated scene CCT from Camera2 metadata
uniform float uGreenTint;    // -0.5..+0.5 subtle green/magenta shift

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

void main() {
    vec3 rgb = max(texture(uInputTex, vUv).rgb, vec3(0.0));
    float evMult = exp2(uExposureBiasEv);

    float rKelv = 1.0;
    float bKelv = 1.0;
    if (uTargetKelvin > 100.0 && uSceneKelvin > 100.0) {
        float miredShift = clamp((1000000.0 / uSceneKelvin) - (1000000.0 / uTargetKelvin), -120.0, 160.0);
        rKelv = exp2(miredShift * 0.0038);
        bKelv = exp2(-miredShift * 0.0044);
    }

    float rGain = pow(1.028, uWbRedShift) * rKelv;
    float gGain = pow(1.22, uGreenTint);
    float bGain = pow(1.028, uWbBlueShift) * bKelv;
    vec3 wbShift = vec3(rGain, gGain, bGain);
    float norm = max(dot(wbShift, LUMA_709), 1e-5);
    wbShift /= norm;

    vec3 outRgb = max(rgb * evMult * wbShift, vec3(0.0));
    fragColor = vec4(outRgb, 1.0);
}
