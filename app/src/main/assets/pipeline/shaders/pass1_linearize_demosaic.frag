#version 320 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform highp usampler2D uRawTex;
uniform ivec2 uSensorSize;
uniform int uBayerPattern; // 0=RGGB, 1=GRBG, 2=GBRG, 3=BGGR
uniform int uDemosaicMode; // 0=bilinear (fast preview), 1=Malvar-He-Cutler 5x5 (full-res capture)
uniform vec4 uBlackLevel;
uniform float uWhiteLevel;
uniform vec3 uWbGains;
uniform mat3 uCamToLinearSrgb;

float readNormalizedRaw(ivec2 coord) {
    ivec2 c = clamp(coord, ivec2(0), uSensorSize - 1);
    uint rawVal = texelFetch(uRawTex, c, 0).r;
    int blIdx = ((c.y & 1) << 1) | (c.x & 1);
    float bl = uBlackLevel[blIdx];
    float denom = max(uWhiteLevel - bl, 1.0);
    return max(0.0, (float(rawVal) - bl) / denom);
}

void main() {
    ivec2 p = clamp(ivec2(vUv * vec2(uSensorSize)), ivec2(0), uSensorSize - 1);

    int shiftX = (uBayerPattern == 1 || uBayerPattern == 3) ? 1 : 0;
    int shiftY = (uBayerPattern == 2 || uBayerPattern == 3) ? 1 : 0;
    int rx = (p.x + shiftX) & 1;
    int ry = (p.y + shiftY) & 1;

    float c = readNormalizedRaw(p);
    float n = readNormalizedRaw(p + ivec2(0, -1));
    float s = readNormalizedRaw(p + ivec2(0, 1));
    float w = readNormalizedRaw(p + ivec2(-1, 0));
    float e = readNormalizedRaw(p + ivec2(1, 0));
    float nw = readNormalizedRaw(p + ivec2(-1, -1));
    float ne = readNormalizedRaw(p + ivec2(1, -1));
    float sw = readNormalizedRaw(p + ivec2(-1, 1));
    float se = readNormalizedRaw(p + ivec2(1, 1));

    vec3 camRgb;
    if (uDemosaicMode == 1) {
        // Malvar-He-Cutler (2004) 5x5 gradient-corrected linear demosaic
        float n2 = readNormalizedRaw(p + ivec2(0, -2));
        float s2 = readNormalizedRaw(p + ivec2(0, 2));
        float w2 = readNormalizedRaw(p + ivec2(-2, 0));
        float e2 = readNormalizedRaw(p + ivec2(2, 0));

        float cardinal2 = n + s + w + e;
        float diag = nw + ne + sw + se;
        float outer = n2 + s2 + w2 + e2;

        float gAtRb = (4.0 * c + 2.0 * cardinal2 - outer) * 0.125;
        float rbAtRb = (6.0 * c + 2.0 * diag - 1.5 * outer) * 0.125;
        float horizAtG = (5.0 * c + 4.0 * (w + e) - (diag + w2 + e2) + 0.5 * (n2 + s2)) * 0.125;
        float vertAtG = (5.0 * c + 4.0 * (n + s) - (diag + n2 + s2) + 0.5 * (w2 + e2)) * 0.125;

        if (rx == 0 && ry == 0) {
            camRgb = vec3(c, gAtRb, rbAtRb);
        } else if (rx == 1 && ry == 0) {
            camRgb = vec3(horizAtG, c, vertAtG);
        } else if (rx == 0 && ry == 1) {
            camRgb = vec3(vertAtG, c, horizAtG);
        } else {
            camRgb = vec3(rbAtRb, gAtRb, c);
        }
        camRgb = max(camRgb, vec3(0.0));
    } else {
        // Fast 3x3 symmetric bilinear demosaic for live viewfinder preview
        if (rx == 0 && ry == 0) {
            camRgb = vec3(c, 0.25 * (n + s + w + e), 0.25 * (nw + ne + sw + se));
        } else if (rx == 1 && ry == 0) {
            camRgb = vec3(0.5 * (w + e), c, 0.5 * (n + s));
        } else if (rx == 0 && ry == 1) {
            camRgb = vec3(0.5 * (n + s), c, 0.5 * (w + e));
        } else {
            camRgb = vec3(0.25 * (nw + ne + sw + se), 0.25 * (n + s + w + e), c);
        }
    }

    // Clamp after white-balance multiplication in camera space to prevent magenta highlight clipping.
    vec3 wbCam = min(camRgb * uWbGains, vec3(1.0));
    vec3 linearSrgb = max(uCamToLinearSrgb * wbCam, vec3(0.0));
    fragColor = vec4(linearSrgb, 1.0);
}
