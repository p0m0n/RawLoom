package com.devalexbyte.rawloom.gl

object LumaShaders {

    val VERTEX_SHADER: String = """
        #version 300 es
        precision highp float;

        layout(location = 0) in vec2 aPosition;
        layout(location = 1) in vec2 aTexCoord;

        uniform vec2 uScale;
        uniform vec2 uOffset;
        uniform float uRotationRad;
        uniform float uImageAspect;

        out vec2 vTexCoord;
        out vec2 vScreenUv;

        void main() {
            vTexCoord = aTexCoord;

            vec2 pos = aPosition;
            pos.x *= uImageAspect;
            float c = cos(uRotationRad);
            float s = sin(uRotationRad);
            pos = mat2(c, -s, s, c) * pos;
            pos.x /= max(uImageAspect, 0.0001);

            vec2 finalPos = pos * uScale + uOffset;
            vScreenUv = finalPos * 0.5 + 0.5;
            gl_Position = vec4(finalPos, 0.0, 1.0);
        }
    """.trimIndent()

    val FRAGMENT_SHADER: String = """
        #version 300 es
        precision highp float;
        precision highp sampler3D;

        in vec2 vTexCoord;
        in vec2 vScreenUv;

        uniform sampler2D uTexture;
        uniform sampler3D uLutTex;
        uniform int uHasLut;
        uniform float uLutSize;
        uniform float uLutIntensity;
        uniform vec2 uTexelSize;

        // Before / After
        uniform int uShowOriginal;
        uniform int uSplitEnabled;
        uniform float uSplitPos;

        // Light
        uniform float uExposure;
        uniform float uContrast;
        uniform float uHighlights;
        uniform float uShadows;
        uniform float uWhites;
        uniform float uBlacks;

        // Color
        uniform float uTemperature;
        uniform float uTint;
        uniform float uVibrance;
        uniform float uSaturation;

        // 8-band HSL (x=hue, y=sat, z=lum)
        uniform vec3 uHsl[8];

        // Detail & Effects
        uniform float uClarity;
        uniform float uSharpen;
        uniform float uVignette;
        uniform float uGrain;

        out vec4 fragColor;

        float luma(vec3 c) {
            return dot(c, vec3(0.2126, 0.7152, 0.0722));
        }

        vec3 rgbToHsl(vec3 c) {
            float maxC = max(max(c.r, c.g), c.b);
            float minC = min(min(c.r, c.g), c.b);
            float l = 0.5 * (maxC + minC);
            float d = maxC - minC;
            float s = 0.0;
            float h = 0.0;
            if (d > 1e-5) {
                s = l > 0.5 ? d / max(2.0 - maxC - minC, 1e-5) : d / max(maxC + minC, 1e-5);
                if (maxC == c.r) {
                    h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
                } else if (maxC == c.g) {
                    h = (c.b - c.r) / d + 2.0;
                } else {
                    h = (c.r - c.g) / d + 4.0;
                }
                h /= 6.0;
            }
            return vec3(h, s, l);
        }

        float hue2rgb(float p, float q, float t) {
            if (t < 0.0) t += 1.0;
            if (t > 1.0) t -= 1.0;
            if (t < 1.0 / 6.0) return p + (q - p) * 6.0 * t;
            if (t < 0.5) return q;
            if (t < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - t) * 6.0;
            return p;
        }

        vec3 hslToRgb(vec3 hsl) {
            if (hsl.y <= 1e-5) return vec3(hsl.z);
            float q = hsl.z < 0.5 ? hsl.z * (1.0 + hsl.y) : hsl.z + hsl.y - hsl.z * hsl.y;
            float p = 2.0 * hsl.z - q;
            return vec3(
                hue2rgb(p, q, hsl.x + 1.0 / 3.0),
                hue2rgb(p, q, hsl.x),
                hue2rgb(p, q, hsl.x - 1.0 / 3.0)
            );
        }

        float angularWeight(float h, float center, float width) {
            float diff = abs(h - center);
            diff = min(diff, 1.0 - diff);
            return smoothstep(width, 0.0, diff);
        }

        vec3 applyHslMixer(vec3 rgb) {
            vec3 hsl = rgbToHsl(clamp(rgb, 0.0, 1.0));
            if (hsl.y < 0.02) return rgb;

            const float centers[8] = float[8](
                0.0, 0.0833, 0.1667, 0.3333, 0.50, 0.6389, 0.7778, 0.90
            );
            const float widths[8] = float[8](
                0.09, 0.085, 0.11, 0.14, 0.13, 0.13, 0.13, 0.11
            );

            float dH = 0.0;
            float dS = 0.0;
            float dL = 0.0;
            for (int i = 0; i < 8; ++i) {
                float w = angularWeight(hsl.x, centers[i], widths[i]);
                dH += w * uHsl[i].x;
                dS += w * uHsl[i].y;
                dL += w * uHsl[i].z;
            }

            hsl.x = fract(hsl.x + dH * 0.12);
            hsl.y = clamp(hsl.y * (1.0 + dS), 0.0, 1.0);
            hsl.z = clamp(hsl.z + dL * 0.25 * hsl.y, 0.0, 1.0);
            return hslToRgb(hsl);
        }

        float hash12(vec2 p) {
            vec3 p3 = fract(vec3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        void main() {
            vec3 baseColor = texture(uTexture, vTexCoord).rgb;

            // Split-screen vertical divider line
            if (uSplitEnabled == 1 && abs(vScreenUv.x - uSplitPos) < 0.0022) {
                fragColor = vec4(1.0, 1.0, 1.0, 1.0);
                return;
            }

            if (uShowOriginal == 1 || (uSplitEnabled == 1 && vScreenUv.x < uSplitPos)) {
                fragColor = vec4(clamp(baseColor, 0.0, 1.0), 1.0);
                return;
            }

            float expMul = exp2(uExposure);
            vec3 c = baseColor * expMul;

            // 2. White Balance (Temperature & Tint)
            c.r *= (1.0 + uTemperature * 0.22 + uTint * 0.06);
            c.g *= (1.0 - uTint * 0.14);
            c.b *= (1.0 - uTemperature * 0.22 + uTint * 0.06);
            c = max(c, vec3(0.0));

            // 3. Tone Recovery: Highlights / Shadows / Whites / Blacks
            float y = luma(c);
            float shadowMask = pow(1.0 - clamp(y, 0.0, 1.0), 2.2);
            float highlightMask = pow(clamp(y, 0.0, 1.0), 2.2);
            float blackMask = smoothstep(0.32, 0.0, y);
            float whiteMask = smoothstep(0.68, 1.0, y);

            float toneLift =
                uShadows * 0.42 * shadowMask +
                uHighlights * 0.42 * highlightMask +
                uBlacks * 0.22 * blackMask +
                uWhites * 0.22 * whiteMask;
            c = max(c + vec3(toneLift), vec3(0.0));

            // 4. Contrast around 0.5 pivot
            float contrastFactor = 1.0 + uContrast * 0.65;
            c = (c - 0.5) * contrastFactor + 0.5;
            c = clamp(c, 0.0, 1.0);

            // 5. Local Clarity & Sharpening (exposure-matched 3x3 unsharp mask)
            if (abs(uClarity) > 0.001 || uSharpen > 0.001) {
                vec3 blur = (
                    texture(uTexture, vTexCoord + vec2(-uTexelSize.x, -uTexelSize.y)).rgb +
                    texture(uTexture, vTexCoord + vec2( 0.0,          -uTexelSize.y)).rgb +
                    texture(uTexture, vTexCoord + vec2( uTexelSize.x, -uTexelSize.y)).rgb +
                    texture(uTexture, vTexCoord + vec2(-uTexelSize.x,  0.0)).rgb +
                    texture(uTexture, vTexCoord + vec2( uTexelSize.x,  0.0)).rgb +
                    texture(uTexture, vTexCoord + vec2(-uTexelSize.x,  uTexelSize.y)).rgb +
                    texture(uTexture, vTexCoord + vec2( 0.0,           uTexelSize.y)).rgb +
                    texture(uTexture, vTexCoord + vec2( uTexelSize.x,  uTexelSize.y)).rgb
                ) * 0.125;
                vec3 detail = (baseColor - blur) * expMul;
                float yClamped = clamp(y, 0.0, 1.0);
                float midWeight = 4.0 * yClamped * (1.0 - yClamped);
                c += detail * (uSharpen * 1.15 + uClarity * 0.75 * midWeight);
                c = clamp(c, 0.0, 1.0);
            }

            // 6. Vibrance & Saturation
            float maxC = max(max(c.r, c.g), c.b);
            float minC = min(min(c.r, c.g), c.b);
            float sat = maxC - minC;
            float gray = luma(c);
            float vibAmount = uVibrance * (1.0 - sat);
            c = mix(vec3(gray), c, clamp(1.0 + vibAmount + uSaturation, 0.0, 2.5));
            c = clamp(c, 0.0, 1.0);

            // 7. 8-Band HSL Mixer
            c = applyHslMixer(c);

            // 8. Optional .cube 3D LUT with exact half-texel domain remapping
            if (uHasLut == 1 && uLutIntensity > 0.001 && uLutSize > 1.0) {
                vec3 lutCoord = (clamp(c, 0.0, 1.0) * (uLutSize - 1.0) + 0.5) / uLutSize;
                vec3 lutColor = texture(uLutTex, lutCoord).rgb;
                c = mix(c, lutColor, clamp(uLutIntensity, 0.0, 1.0));
            }

            // 9. Vignette
            if (abs(uVignette) > 0.001) {
                vec2 centered = vTexCoord - 0.5;
                float dist = dot(centered, centered) * 2.4;
                float vig = 1.0 + uVignette * smoothstep(0.18, 1.0, dist);
                c *= max(vig, 0.0);
            }

            // 10. Film Grain
            if (uGrain > 0.001) {
                float n = (hash12(gl_FragCoord.xy) - 0.5) * uGrain * 0.18;
                c += vec3(n);
            }

            fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
        }
    """.trimIndent()
}
