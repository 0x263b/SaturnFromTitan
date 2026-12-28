#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform vec2  u_res;       // render size in pixels
uniform float u_time;      // seconds of visible time
uniform float u_wind;      // cloud travel, already scaled by the speed control
uniform float u_off;       // home-screen page, -1..1, times parallax strength
uniform float u_lift;      // from tilting the phone: positive moves the scene down, near things most
uniform float u_dist;      // 0 = Saturn close, 1 = far away
uniform float u_height;    // 0 = down by the peaks, 1 = top of the sky
uniform float u_turn;      // planet rotation in the sky, radians, clockwise
uniform float u_tilt;      // ring opening, radians: 0 = edge-on
uniform float u_cloud;     // 0 = clear, 1 = overcast
uniform float u_white;     // 0 = golden Saturn, 1 = nearly white (set per scheme)
uniform float u_snow;      // 0 = bare rock, 1 = buried
uniform float u_hue;       // radians added to every colour
uniform vec3  u_pal[8];    // see schemes.json for the order
uniform sampler2D u_noise; // r: clouds, b: fine grain
uniform sampler2D u_far, u_mid, u_near; // r: light, g: snow potential, b: coverage, a: rock shade

const vec3 SUN = vec3(-0.802, 0.401, 0.441);

float hash2(vec2 p){ p = fract(p * vec2(0.1031, 0.1130)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x * 7.13); }
float n1(vec2 p){ return texture2D(u_noise, p).r; }

vec3 skyColor(float h, float top){
  float t = h / top;
  vec3 c = mix(u_pal[2], u_pal[1], smoothstep(0.0, 0.50, t));
  return mix(c, u_pal[0], smoothstep(0.32, 1.0, t));
}

float stars(vec2 p){
  vec2 g = p * 22.0, id = floor(g), f = fract(g) - 0.5;
  float r = hash2(id + 71.0), b = hash2(id + 13.7);
  vec2 o = (vec2(hash2(id + 3.1), hash2(id + 9.2)) - 0.5) * 0.7;
  float tw = 0.8 + 0.2 * sin(u_time * (0.5 + 2.0 * b) + r * 40.0);
  return step(0.62, r) * smoothstep(0.035 + 0.06 * b * b * b, 0.0, length(f - o)) * tw * (0.3 + 0.9 * b);
}

float band(float r, float a, float b, float w){ return smoothstep(a - w, a + w, r) * smoothstep(b + w, b - w, r); }

// Ring brightness (x) and opacity (y) at a radius measured in planet radii; w is the edge softness.
vec2 ringAt(float r, float w){
  float fine = texture2D(u_noise, vec2(r * 1.10, 0.37)).r, finer = texture2D(u_noise, vec2(r * 3.7, 0.71)).r;
  w = clamp(w, 0.006, 0.6);
  float c = band(r, 1.25, 1.52, max(w, 0.02));
  float b = band(r, 1.53, 1.947, w);
  float a = band(r, 2.027, 2.267, w) * (1.0 - 0.7 * smoothstep(0.012, 0.004, abs(r - 2.205)) * smoothstep(0.022, 0.008, w));
  float grain = mix(0.72 + 0.36 * fine + 0.16 * finer, 0.98, smoothstep(0.03, 0.3, w));
  float bright = c * 0.42 + b * (0.80 + 0.22 * smoothstep(1.55, 1.85, r)) + a * 0.68;
  return vec2(bright * grain, c * 0.30 + b * 0.97 + a * 0.80);
}

// Colour in rgb, coverage in a. q is in planet radii, already rolled so the rings lie level.
vec4 saturn(vec2 q, vec3 sun, float SB, float CB, float flat_, float px){
  vec3 N = vec3(0.0, CB, SB);
  // globe, slightly flattened at the poles
  vec2 e = vec2(q.x, q.y / flat_);
  float r = length(e), z = sqrt(max(1.0 - r * r, 0.0));
  vec3 n = vec3(e, z);
  float lat = dot(n, N);
  float w = (n1(vec2(n.x * 0.10 + u_time * 0.0006, lat * 0.7)) - 0.5) * 0.05;
  float bl = lat + w;
  float bands = texture2D(u_noise, vec2(0.13, bl * 0.42)).r;
  float bands2 = texture2D(u_noise, vec2(0.61, bl * 1.20)).r;
  vec3 g = mix(vec3(0.70, 0.52, 0.34), vec3(1.0, 0.89, 0.68), smoothstep(0.15, 0.85, bands * 0.65 + bands2 * 0.35));
  g = mix(g, vec3(0.62, 0.60, 0.50), smoothstep(0.62, 0.95, lat) * 0.7);
  g = mix(g, vec3(1.0, 0.985, 0.96) * (0.60 + 0.42 * dot(g, vec3(0.333))), u_white);
  float lit = dot(n, sun);
  float day = smoothstep(-0.10, 0.75, lit);
  // shadow the rings cast on the globe
  float ns = dot(sun, N);                        // which face of the rings is sunlit
  float t = -lat / (abs(ns) < 0.03 ? 0.03 : ns);
  vec3 hit = n + sun * t;
  float sh = t > 0.0 ? ringAt(length(hit), px).y : 0.0;
  g *= day * (1.0 - 0.82 * sh) * mix(0.72 + 0.28 * z, 1.0, u_white) * (1.12 - 0.04 * u_white);
  float disc = smoothstep(1.0 + px, 1.0 - px, r);

  // rings
  vec2 rp = vec2(q.x, q.y / SB);
  float rr = length(rp);
  vec2 ring = ringAt(rr, px * length(vec2(q.x, q.y / (SB * SB))) / max(rr, 0.1));
  vec3 P = vec3(q.x, q.y, -q.y * CB / SB);       // point on the ring plane
  float along = dot(P, sun);
  float off = length(P - sun * along);
  float dark = along < 0.0 ? smoothstep(1.03, 0.96, off) : 0.0;
  vec3 rc = mix(vec3(1.0, 0.90, 0.74), vec3(1.12, 1.09, 1.05), u_white) * ring.x * mix(0.50, 1.0, smoothstep(-0.12, 0.15, ns)) * (1.0 - 0.96 * dark);
  float front = step(q.y, 0.0);
  float ra = ring.y * max(front, 1.0 - disc);
  vec4 o = vec4(g, disc);
  // night side stays faintly see-through, the way haze would show it
  o.a *= 0.30 + 0.70 * day;
  ra *= 1.0 - 0.75 * dark * (1.0 - disc);
  float cover = ra + o.a * (1.0 - ra);
  o.rgb = (rc * ra + o.rgb * o.a * (1.0 - ra)) / max(cover, 0.001);
  o.a = cover;
  return o;
}

// Cloud density on a flat deck seen in perspective.
float deck(vec2 uv, float cut){
  vec2 w = vec2(n1(uv * 0.35 + 0.2), n1(uv * 0.35 + 0.7)) - 0.5;
  uv += w * 0.16;
  float d = n1(uv) * 0.62 + n1(uv * vec2(2.3, 2.9) + 0.31) * 0.26 + n1(uv * vec2(5.1, 7.3) + 0.77) * 0.12;
  return smoothstep(cut, cut + 0.30, d);
}

vec3 clouds(vec3 c, vec2 p, float top, float clear){
  float h = max(p.y, 0.0), x = p.x + u_off * 0.070;
  float k = 1.0 / (h / top * 1.15 + 0.20);
  float cut = mix(0.92, 0.26, u_cloud);
  // high wisps, combed out by the wind
  vec2 u1 = vec2(x * k * 0.085 + u_wind * 0.0040, k * 0.30 + x * 0.045 + 0.11);
  float d1 = deck(u1, cut + 0.05);
  c = mix(c, mix(u_pal[3], c, 0.25), d1 * 0.55 * clear);
  // lower, heavier bank with a sunlit edge
  vec2 u2 = vec2(x * k * 0.150 + u_wind * 0.0085, k * 0.235 + 0.53);
  float d2 = deck(u2, cut);
  float toSun = deck(u2 + vec2(-0.020, -0.022), cut);
  float edge = clamp(0.42 + (d2 - toSun) * 1.5, 0.0, 1.0);
  vec3 body = mix(u_pal[4], u_pal[3], edge * (1.0 - 0.35 * d2));
  body = mix(body, u_pal[2], 0.45 * exp(-h / top * 5.0));
  return mix(c, body, d2 * 0.90 * clear);
}

float snowOn(vec4 m){
  float cut = u_snow < 0.5 ? mix(1.0, 0.39, u_snow * 2.0) : mix(0.39, 0.0, u_snow * 2.0 - 1.0);
  return smoothstep(cut, cut + 0.13, m.g);
}

float cover(vec4 m){ return smoothstep(0.10, 0.52, m.b); }

vec3 ground(vec4 m, float snow){
  float amb = min(m.r, 0.3) / 0.3, sun = max(m.r - 0.3, 0.0) / 0.7;
  vec3 alb = mix(u_pal[7] * m.a * 1.12, vec3(0.96, 0.98, 1.0), snow);
  return alb * (u_pal[6] * (amb * 0.75 + 0.03) + u_pal[5] * sun * 1.12);
}

vec4 layer(sampler2D t, vec2 p, vec2 shift){
  p += shift;
  vec4 m = texture2D(t, vec2(p.x / 2.24 + 0.5, (0.79 - p.y) / 1.54));
  m.b *= step(p.y, 0.788);
  return m;
}

vec3 hueShift(vec3 c, float a){
  vec3 k = vec3(0.57735);
  float cs = cos(a);
  return c * cs + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - cs);
}

void main(){
  float s = max(u_res.x * 0.5, min(u_res.x, u_res.y * 0.62));
  float ground0 = 0.30 * u_res.y;
  vec2 p = vec2(gl_FragCoord.x - 0.5 * u_res.x, gl_FragCoord.y - ground0) / s;
  float top = 0.70 * u_res.y / s, h = max(p.y, 0.0);

  // sky
  vec3 c = skyColor(h, top);
  vec3 starry = stars(p + vec2(u_off * 0.012, 0.0)) * smoothstep(0.30, 0.85, h / top) * mix(vec3(1.0), u_pal[3], 0.4);

  // Saturn
  float R = 0.62 * exp(-2.25 * u_dist) * min(1.0, top / 1.1);
  vec2 pc = vec2(-0.045 - 0.02 * u_dist - u_off * 0.030, top * (mix(0.60, 0.585, u_dist) + (u_height - 0.5) * (u_height > 0.5 ? 0.48 : 0.76)));
  float RC = cos(u_turn), RS = sin(u_turn);
  float SB = max(sin(u_tilt), 0.012), CB = cos(u_tilt);
  float flat_ = sqrt(0.82 * CB * CB + SB * SB);  // the squashed poles look rounder from above
  mat2 roll = mat2(RC, RS, -RS, RC);
  pc.y -= u_lift * 0.06;
  vec2 q = roll * (p - pc) / R;
  vec3 sun = normalize(vec3(roll * SUN.xy, SUN.z));
  vec4 sat = saturn(q, sun, SB, CB, flat_, 1.2 / (s * R));
  sat.rgb *= mix(vec3(1.0), u_pal[5], 0.55 * (1.0 - u_white));
  float air = 0.90 + 0.08 * u_white - 0.45 * exp(-h / top * 4.5);
  float glow = exp(-max(length(q) - 1.0, 0.0) * 1.6);
  c += starry * (1.0 - sat.a) * smoothstep(0.97, 1.01, length(vec2(q.x, q.y / flat_))) + u_pal[2] * glow * 0.10;
  c = mix(c, sat.rgb + c * (0.22 - 0.12 * u_white), sat.a * air);

  // a small moon gliding along the ring plane
  float a = u_time * 0.006 + 2.6;
  vec2 mo = vec2(cos(a) * 3.1, sin(a) * 3.1 * SB);
  vec2 mq = (q - mo) / 0.095;
  float mr = length(mq);
  float behind = step(0.0, mo.y) * step(length(q), 1.0);
  float ml = dot(vec3(mq, sqrt(max(1.0 - mr * mr, 0.0))), sun);
  c = mix(c, vec3(0.95, 0.93, 0.88) * smoothstep(-0.05, 0.6, ml) + c * 0.25, smoothstep(1.15, 0.85, mr) * (1.0 - behind) * air);

  // clouds thin out a little in front of the planet so it stays readable
  float clear = 1.0 - 0.50 * smoothstep(2.3, 0.8, length(q));
  c = clouds(c, p, top, clear);

  // mountains, back to front, with drifting mist between the ranges
  vec3 haze = u_pal[2];
  float mist = n1(vec2((p.x + u_off * 0.090) * 0.35 + u_wind * 0.006, p.y * 0.9 + 0.2));
  float mist2 = n1(vec2((p.x + u_off * 0.200) * 0.55 + u_wind * 0.010, p.y * 1.4 + 0.6));

  vec4 m = layer(u_far, p, vec2(u_off * 0.050, u_lift * 0.10));
  c = mix(c, mix(ground(m, snowOn(m)), haze, 0.36 + 0.34 * exp(-h * 9.0)), cover(m));
  c = mix(c, haze, smoothstep(0.17, -0.02, p.y) * (0.20 + 0.65 * mist));

  m = layer(u_mid, p, vec2(u_off * 0.130, u_lift * 0.35));
  float ice = (1.0 - smoothstep(0.74, 0.94, m.b)) * step(p.y + u_lift * 0.35, -0.01);
  float snow = snowOn(m);
  vec3 land = ground(m, snow);
  vec3 refl = skyColor(-p.y * 1.7, top) * 0.75 + u_pal[5] * 0.16 * exp(-pow((p.x + 0.05 + u_off * 0.030 + 0.03 * (mist2 - 0.5)) * 4.5, 2.0));
  land = mix(land, mix(refl, land * 0.9 + refl * 0.15, snow * 0.85), ice);
  c = mix(c, mix(land, haze, 0.07 + 0.22 * exp(-abs(p.y) * 14.0)), cover(m));
  c = mix(c, haze, smoothstep(0.03, -0.12, p.y) * smoothstep(-0.36, -0.14, p.y) * smoothstep(0.45, 0.95, mist2) * 0.50);

  m = layer(u_near, p, vec2(u_off * 0.300, u_lift));
  snow = snowOn(m);
  land = ground(m, snow);
  vec2 gp = (p + vec2(u_off * 0.300, u_lift)) * 200.0, g = floor(gp);
  float gl = step(0.9965, hash2(g)) * snow * step(0.55, m.r) * smoothstep(0.45, 0.10, length(gp - g - 0.5));
  land += gl * (0.5 + 0.5 * sin(u_time * 1.6 + hash2(g + 5.0) * 60.0)) * 0.6;
  c = mix(c, land, cover(m));
  c *= 1.0 - 0.35 * smoothstep(-0.35, -0.75, p.y);

  if (abs(u_hue) > 0.001) c = hueShift(c, u_hue);
  c += (hash2(gl_FragCoord.xy + 0.5) - 0.5) / 110.0;
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
