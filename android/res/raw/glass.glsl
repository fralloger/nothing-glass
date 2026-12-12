#version 300 es
precision highp float;

uniform sampler2D uImg, uOld;      // current picture and the one fading out
uniform vec2 uRes, uCrop, uOldCrop;
uniform float uRib;                // size of one glass element, px
uniform float uRefr, uLight;       // user settings
uniform float uAmount;             // 0 = clear, 1 = full effect
uniform float uFade;               // how much of the old picture is still visible
uniform float uShift;              // glass moves when home screens are swiped, px
uniform int uType;
uniform vec2 uTilt;                // how the phone is held, -1..1
uniform float uGlint;              // 1 = a reflection that follows the tilt
out vec4 outColor;

float ribLine = 0.0;               // highlight along a rib, set by ribs()

vec3 pick(vec2 p) {
  p = clamp(p, vec2(0.5), uRes - 0.5);
  vec2 uv = p / uRes - 0.5;
  vec3 c = texture(uImg, uv * uCrop + 0.5).rgb;
  if (uFade > 0.0) c = mix(c, texture(uOld, uv * uOldCrop + 0.5).rgb, uFade);
  return c;
}

float hash(vec2 p) {
  vec3 q = fract(vec3(p.xyx) * 0.1031);
  q += dot(q, q.yzx + 33.33);
  return fract((q.x + q.y) * q.z);
}

float noise(vec2 p) {
  vec2 i = floor(p), f = fract(p);
  f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
             mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

// average over a disc; the golden angle spreads the samples evenly
vec3 blurred(vec2 p, float radius, float turn) {
  vec3 sum = vec3(0.0);
  for (int k = 0; k < 20; k++) {
    float r = sqrt((float(k) + 0.5) / 20.0) * radius;
    float a = float(k) * 2.399963 + turn;
    sum += pick(p + vec2(cos(a), sin(a)) * r);
  }
  return sum / 20.0;
}

// Ribbed glass. n points across the ribs. With n = (1, 0) and no wave this is the
// Nothing OS filter: the constants are measured from a before/after screenshot pair.
vec3 ribs(vec2 p, vec2 n, float wave) {
  vec2 m = vec2(-n.y, n.x);
  vec3 sum = vec3(0.0);
  for (int i = 0; i < 4; i++) {
    vec2 q = p + n * ((float(i) + 0.5) / 4.0 - 0.5);
    float a = dot(q, n) + wave * uRib * sin(dot(q, m) / (uRib * 2.6)) - uShift;
    float u = fract(a / uRib + 0.275);
    float across = uRib * (11.85 * (u - 0.407) * (u - 0.407) - 0.095);
    float along = -uRib * (3.61 * (u - 0.386) * (u - 0.386) + 0.035);
    vec3 c = pick(q + (n * across + m * along) * uRefr * uAmount);
    vec3 lit = c * 0.922 + (-3.9 + 72.0 * (u - 0.42) * (u - 0.42)) / 255.0;
    sum += mix(c, lit, uLight * uAmount);
    // a thin highlight that runs across each rib as the phone turns
    float d = (u - 0.5 - 0.38 * uTilt.x) / 0.09;
    ribLine += exp(-d * d) / 4.0;
  }
  return sum / 4.0;
}

// broad diagonal band of light that slides over the screen as the phone tilts
float sheen(vec2 p) {
  float across = (p.x + p.y * 0.45) / uRes.x;
  float d = (across - 1.0 - uTilt.x * 0.9 - uTilt.y * 0.7) / 0.42;
  return exp(-d * d);
}

vec3 frosted(vec2 p) {
  vec2 g = vec2(p.x - uShift, p.y) / max(2.0, uRib / 7.0);
  vec2 bump = vec2(noise(g), noise(g + 37.0)) - 0.5;
  float strength = uRefr * uAmount;
  vec3 c = blurred(p + bump * uRib * 1.1 * strength, uRib * 0.65 * strength, hash(p) * 6.2831853);
  return mix(c, c * 0.9 + 0.07, uLight * uAmount);
}

vec3 blocks(vec2 p) {
  float cell = uRib * 3.0;
  vec3 sum = vec3(0.0);
  for (int i = 0; i < 4; i++) {
    vec2 q = p + (vec2(float(i % 2), float(i / 2)) - 0.5) * 0.5;
    vec2 d = fract(vec2(q.x - uShift, q.y) / cell) - 0.5;
    vec3 c = pick(q + d * (0.35 + 3.5 * d * d) * cell * uRefr * uAmount);
    float edge = max(abs(d.x), abs(d.y));
    vec3 lit = c * (1.0 - 0.35 * smoothstep(0.40, 0.50, edge))
             + 0.16 * smoothstep(0.38, 0.47, max(-d.x, -d.y)) * (1.0 - smoothstep(0.47, 0.50, edge));
    sum += mix(c, lit, uLight * uAmount);
  }
  return sum / 4.0;
}

// one layer of drops on a jittered grid, blended over col
vec3 dropLayer(vec3 col, vec2 p, float cell, float seed, float empty) {
  vec2 g = vec2(p.x - uShift, p.y) / cell;
  vec2 id = floor(g) + seed;
  if (hash(id) < empty) return col;
  vec2 center = (vec2(hash(id + 11.0), hash(id + 23.0)) - 0.5) * 0.36;
  float radius = 0.16 + 0.15 * hash(id + 5.0);
  vec2 d = (fract(g) - 0.5 - center) * vec2(1.08, 0.92) / radius;
  float r = length(d);
  float soft = 1.5 / (radius * cell);
  float inside = 1.0 - smoothstep(1.0 - soft, 1.0 + soft, r);
  // soft shadow under the drop
  float shadow = (1.0 - smoothstep(0.9, 1.35, length(d - vec2(0.0, 0.22)))) * (1.0 - inside);
  col *= 1.0 - 0.28 * shadow * uLight * uAmount;
  if (inside <= 0.0) return col;
  // a drop is a small lens that turns the picture upside down
  vec3 c = pick(p - d * radius * cell * (1.4 + 1.6 * r * r) * uRefr * uAmount);
  float rim = smoothstep(0.55, 1.0, r);
  float glint = 1.0 - smoothstep(0.05, 0.30, length(d - vec2(-0.35, -0.42)));
  c *= 1.0 - 0.38 * rim * uLight;
  c += (0.55 * glint + 0.22 * rim * max(0.0, d.y)) * uLight;
  return mix(col, c, inside * uAmount);
}

vec3 drops(vec2 p) {
  // slightly misted glass between the drops
  vec3 col = blurred(p, uRib * 0.22 * uAmount, hash(p) * 6.2831853);
  col = dropLayer(col, p, uRib * 1.7, 71.0, 0.55);
  col = dropLayer(col, p, uRib * 4.2, 3.0, 0.40);
  return col;
}

void main() {
  vec2 p = vec2(gl_FragCoord.x, uRes.y - gl_FragCoord.y);
  if (uAmount <= 0.0) {
    outColor = vec4(pick(p), 1.0);
    return;
  }
  vec3 c;
  if (uType == 1) c = ribs(p, vec2(0.0, 1.0), 0.0);                 // across
  else if (uType == 2) c = ribs(p, vec2(0.7071068, 0.7071068), 0.0); // diagonal
  else if (uType == 3) c = ribs(p, vec2(1.0, 0.0), 0.9);             // wave
  else if (uType == 4) c = frosted(p);
  else if (uType == 5) c = blocks(p);
  else if (uType == 6) c = drops(p);
  else c = ribs(p, vec2(1.0, 0.0), 0.0);                             // Nothing OS
  if (uGlint > 0.0) {
    float s = sheen(p);
    float shine = s * (uType >= 4 ? 0.22 : 0.10) + ribLine * (0.04 + 0.34 * s);
    c += (1.0 - c) * shine * uAmount;
  }
  outColor = vec4(c, 1.0);
}
