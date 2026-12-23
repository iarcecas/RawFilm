#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uInputTex;
uniform int uDynamicRange; // 100, 200, or 400

const vec3 LUMA_709 = vec3(0.2126, 0.7152, 0.0722);

void main() {
    vec3 rgb = max(texture(uInputTex, vUv).rgb, vec3(0.0));

    float gain = 1.0;
    float knee = 0.85;
    float rolloffScale = 0.50;

    if (uDynamicRange > 300) {
        // DR400: deeper shadow lift + wide highlight shoulder
        gain = 1.55;
        knee = 0.26;
        rolloffScale = 0.95;
    } else if (uDynamicRange > 150) {
        // DR200: gentle shadow lift + smooth Fuji DR200 highlight shoulder
        gain = 1.25;
        knee = 0.38;
        rolloffScale = 0.75;
    }

    vec3 lifted = max(rgb * gain, vec3(0.0));
    float luma = dot(lifted, LUMA_709);

    vec3 outRgb = lifted;
    if (luma > knee) {
        float span = max(1.0 - knee, 1e-4);
        float d = luma - knee;
        float lumaOut = knee + span * (d / max(d + span * rolloffScale, 1e-5));
        vec3 compressed = lifted * (lumaOut / max(luma, 1e-5));
        float desat = smoothstep(knee, 1.2, luma) * 0.25;
        outRgb = mix(compressed, vec3(lumaOut), desat);
    }

    fragColor = vec4(max(outRgb, vec3(0.0)), 1.0);
}
