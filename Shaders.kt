package com.example.fxedit

object Shaders {
    const val VERTEX = """
        attribute vec2 a; uniform mat4 m; varying vec2 v;
        void main() {
            v = (m * vec4(a * 0.5 + 0.5, 0.0, 1.0)).xy;
            gl_Position = vec4(a, 0.0, 1.0);
        }"""

    private const val HEAD = """#extension GL_OES_EGL_image_external : require
        precision mediump float;
        uniform samplerExternalOES t;
        uniform float amt, size, mixv, time, asp;
        varying vec2 v;
        vec3 src(vec2 u) { return texture2D(t, clamp(u, 0.0, 1.0)).rgb; }
        float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
        float rnd(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
        vec3 bright(vec2 r) {
            vec3 sum = vec3(0.0);
            for (int i = 0; i < 16; i++) {
                float an = float(i) * 2.39996;
                float d = sqrt((float(i) + 0.5) / 16.0);
                vec3 c = src(v + vec2(cos(an) / asp, sin(an)) * d * r);
                sum += c * smoothstep(0.55, 0.9, luma(c));
            }
            return sum / 16.0;
        }
        """

    val effects = listOf(
        "Deep Glow" to "c += bright(vec2(0.01 + size * 0.1)) * amt * 3.0;",
        "Halation" to "c += bright(vec2(0.005 + size * 0.05)) * vec3(1.0, 0.3, 0.1) * amt * 3.0;",
        "Vignette" to """vec2 q = (v - 0.5) * vec2(asp, 1.0) / length(vec2(asp, 1.0)) * 2.0;
            c *= 1.0 - amt * smoothstep(size * 0.8, 1.1, length(q));""",
        "Chroma Split" to """vec2 o = (v - 0.5) * amt * (0.02 + size * 0.08);
            c = vec3(src(v + o).r, c.g, src(v - o).b);""",
        "Mosaic" to """vec2 n = vec2(asp, 1.0) * mix(200.0, 15.0, size);
            c = mix(c, src((floor(v * n) + 0.5) / n), amt);""",
        "Fisheye" to """vec2 q = (v - 0.5) * vec2(asp, 1.0);
            float k = amt * (0.2 + size);
            c = src(0.5 + q * (1.0 + k * dot(q, q)) / (1.0 + k * 0.25) / vec2(asp, 1.0));""",
        "VHS Tape" to """float line = floor(v.y * 240.0);
            float j = (rnd(vec2(line, floor(time * 24.0))) - 0.5) * 0.02 * amt;
            vec2 u = v + vec2(j, 0.0);
            float o = 0.003 + size * 0.02;
            vec3 s = vec3(src(u + vec2(o, 0.0)).r, src(u).g, src(u - vec2(o, 0.0)).b);
            s += (rnd(v + fract(time)) - 0.5) * 0.2;
            c = mix(c, s, amt);""",
        "Posterize" to """float n = mix(12.0, 2.0, size);
            c = mix(c, floor(c * n + 0.5) / n, amt);"""
    )

    fun fragment(i: Int) = HEAD + """
        void main() {
            vec3 base = src(v);
            vec3 c = base;
            if (amt > 0.0) { ${effects[i].second} }
            gl_FragColor = vec4(mix(c, base, mixv), 1.0);
        }"""
}
