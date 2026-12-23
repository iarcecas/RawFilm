#version 320 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uImageTex;

vec3 srgbToLinear(vec3 srgbColor) {
    vec3 c = clamp(srgbColor, 0.0, 1.0);
    vec3 lo = c / 12.92;
    vec3 hi = pow(max((c + 0.055) / 1.055, vec3(0.0)), vec3(2.4));
    return mix(lo, hi, step(vec3(0.04045), c));
}

void main() {
    vec3 srgb = texture(uImageTex, vUv).rgb;
    fragColor = vec4(srgbToLinear(srgb), 1.0);
}
