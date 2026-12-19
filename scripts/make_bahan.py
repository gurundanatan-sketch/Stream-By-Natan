#!/usr/bin/env python3
"""
Membuat "bahan unduhan" Natara Studio Live: efek suara & musik latar yang disintesis sendiri
(karya asli, dilepas sebagai CC0 / domain publik), lalu katalognya (bahan.json).
Hasil diunggah ke GitHub Release bertag "bahan"; aplikasi mengunduhnya per item saat live.

Pakai: python3 scripts/make_bahan.py <folder_keluaran>
"""
import json, os, subprocess, sys, wave
import numpy as np

SR = 44100
OUT = sys.argv[1] if len(sys.argv) > 1 else "bahan_out"
os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(26122002)


def t(sec):
    return np.arange(int(SR * sec)) / SR


def env(n, a=0.005, r=0.2, sustain=1.0):
    e = np.ones(n) * sustain
    na, nr = int(SR * a), int(SR * r)
    if na: e[:na] = np.linspace(0, sustain, na)
    if nr: e[-nr:] *= np.linspace(1, 0, nr) ** 2
    return e


def expdecay(n, tau):
    return np.exp(-np.arange(n) / (SR * tau))


def tone(f, sec, kind="sine", tau=None):
    x = t(sec)
    ph = 2 * np.pi * np.cumsum(np.broadcast_to(f, x.shape)) / SR if np.ndim(f) else 2 * np.pi * f * x
    if kind == "sine": y = np.sin(ph)
    elif kind == "tri": y = 2 / np.pi * np.arcsin(np.sin(ph))
    elif kind == "saw": y = 2 * ((ph / (2 * np.pi)) % 1) - 1
    elif kind == "square": y = np.sign(np.sin(ph))
    else: y = np.sin(ph)
    if tau: y *= expdecay(len(y), tau)
    return y


def bell(f, sec=1.5, tau=0.5):
    y = sum(a * tone(f * m, sec, tau=tau / (1 + i * 0.6)) for i, (m, a) in enumerate([(1, 1), (2.76, .5), (5.4, .25), (8.9, .12)]))
    return y * env(len(y), 0.002, 0.05)


def noise(sec):
    return rng.standard_normal(int(SR * sec))


def lp(x, cutoff):
    from scipy.signal import butter, sosfilt
    return sosfilt(butter(4, cutoff / (SR / 2), output="sos"), x)


def hp(x, cutoff):
    from scipy.signal import butter, sosfilt
    return sosfilt(butter(4, cutoff / (SR / 2), btype="high", output="sos"), x)


def bp(x, lo, hi):
    from scipy.signal import butter, sosfilt
    return sosfilt(butter(2, [lo / (SR / 2), hi / (SR / 2)], btype="band", output="sos"), x)


def seq(parts, gap=0.0):
    out = []
    for p in parts:
        out.append(p)
        if gap: out.append(np.zeros(int(SR * gap)))
    return np.concatenate(out)


def mix(*xs):
    n = max(len(x) for x in xs)
    y = np.zeros(n)
    for x in xs: y[:len(x)] += x
    return y


def at(x, sec, total):
    y = np.zeros(int(SR * total)); s = int(SR * sec)
    y[s:s + len(x)] += x[:max(0, len(y) - s)]
    return y


def reverb(x, wet=0.25, sec=1.2):
    ir = noise(sec) * expdecay(int(SR * sec), sec / 5)
    ir = lp(ir, 6000)
    from scipy.signal import fftconvolve
    d = np.concatenate([x, np.zeros(int(SR * sec))])
    w = fftconvolve(x, ir)[:len(d)]
    w = np.pad(w, (0, len(d) - len(w)))
    w /= np.max(np.abs(w)) + 1e-9
    return d * (1 - wet) + w * wet * np.max(np.abs(x))


def norm(x, peak=0.89):
    return x / (np.max(np.abs(x)) + 1e-9) * peak


def stereo(x, width=0.0):
    if width <= 0: return np.stack([x, x], 1)
    d = int(SR * 0.012 * width)
    r = np.concatenate([np.zeros(d), x])[:len(x)]
    return np.stack([x, r * 0.9 + x * 0.1], 1)


NOTE = lambda n: 440 * 2 ** ((n - 69) / 12)

# ------------------------------------------------------------------ efek suara
SFX = {}


def sfx(id, label, mood, kw):
    def deco(fn):
        SFX[id] = dict(label=label, mood=mood, keywords=kw, fn=fn)
        return fn
    return deco


@sfx("bh_ding_lembut", "Ding lembut", "Notifikasi", "ding,notif,pesan")
def _(): return reverb(bell(NOTE(84), 1.4, .45), .2)


@sfx("bh_ding_dua", "Ding dua nada", "Notifikasi", "notif,ding dong,pengumuman")
def _(): return reverb(seq([bell(NOTE(84), .35, .3), bell(NOTE(79), 1.2, .5)]), .2)


@sfx("bh_chime_naik", "Chime naik", "Notifikasi", "sukses,naik,berhasil")
def _(): return reverb(seq([bell(NOTE(n), .12, .2) for n in (72, 76, 79)] + [bell(NOTE(84), 1.2, .5)]), .25)


@sfx("bh_chime_turun", "Chime turun", "Notifikasi", "turun,selesai")
def _(): return reverb(seq([bell(NOTE(n), .12, .2) for n in (84, 79, 76)] + [bell(NOTE(72), 1.2, .5)]), .25)


@sfx("bh_koin", "Koin", "Game", "koin,uang,poin")
def _():
    a = tone(NOTE(83), .08, "square") * .4; b = tone(NOTE(88), .5, "square", tau=.15) * .4
    return lp(seq([a, b]), 7000)


@sfx("bh_naik_level", "Naik level", "Game", "level up,menang,naik level")
def _(): return lp(seq([tone(NOTE(n), .09, "square", tau=.2) * .35 for n in (60, 64, 67, 72, 76, 79)] + [tone(NOTE(84), .5, "square", tau=.25) * .35]), 6000)


@sfx("bh_salah", "Salah", "Game", "salah,gagal,keliru")
def _(): return lp(seq([tone(NOTE(n), .22, "saw", tau=.25) * .5 for n in (55, 50)]), 2500)


@sfx("bh_benar", "Benar", "Game", "benar,betul,tepat")
def _(): return seq([bell(NOTE(76), .15, .2), bell(NOTE(83), .9, .4)])


@sfx("bh_laser", "Laser", "Game", "laser,tembak")
def _():
    f = np.linspace(2200, 200, int(SR * .35)); return tone(f, .35, "square") * expdecay(int(SR * .35), .12) * .4


@sfx("bh_lompat", "Lompat", "Lucu", "lompat,boing")
def _():
    f = np.concatenate([np.linspace(250, 900, int(SR * .18)), np.linspace(900, 700, int(SR * .1))]); return tone(f, .28, "square") * expdecay(len(f), .15) * .35


@sfx("bh_boing", "Boing", "Lucu", "boing,pegas,lucu")
def _():
    x = t(.8); f = 180 + 120 * np.sin(2 * np.pi * 9 * x) * np.exp(-x * 3); return tone(f, .8, "sine") * expdecay(len(x), .3)


@sfx("bh_pop", "Pop", "Lucu", "pop,muncul")
def _():
    f = np.linspace(900, 300, int(SR * .07)); return tone(f, .07) * expdecay(len(f), .02)


@sfx("bh_gelembung", "Gelembung", "Lucu", "gelembung,bubble,air")
def _():
    return seq([(lambda f: tone(f, .09) * expdecay(len(f), .04))(np.linspace(a, a * 2.2, int(SR * .09))) * .6 for a in (400, 600, 500, 800, 700)], .03)


@sfx("bh_trombon_gagal", "Trombon gagal", "Lucu", "gagal,sedih,wah wah")
def _():
    parts = []
    for i, n in enumerate((58, 57, 56)):
        parts.append(lp(tone(NOTE(n), .35, "saw"), 1800) * env(int(SR * .35), .02, .08) * .5)
    x = t(1.1); f = NOTE(55) * (1 + .02 * np.sin(2 * np.pi * 6 * x))
    parts.append(lp(tone(f, 1.1, "saw"), 1500) * env(len(x), .02, .4) * .5)
    return seq(parts)


@sfx("bh_whoosh", "Whoosh", "Transisi", "whoosh,lewat,transisi")
def _():
    n = noise(.7); e = np.sin(np.linspace(0, np.pi, len(n))) ** 2
    return bp(n, 300, 3000) * e


@sfx("bh_swoosh_cepat", "Swoosh cepat", "Transisi", "swoosh,cepat")
def _():
    n = noise(.3); e = np.sin(np.linspace(0, np.pi, len(n))) ** 3
    return bp(n, 800, 6000) * e


@sfx("bh_naik_tegang", "Naik tegang", "Transisi", "naik,riser,tegang")
def _():
    x = t(3); f = np.linspace(110, 880, len(x))
    y = tone(f, 3, "saw") * .3 + bp(noise(3), 500, 4000) * np.linspace(0, .6, len(x))
    return lp(y, 5000) * np.linspace(0, 1, len(x)) ** 2


@sfx("bh_jatuh_boom", "Jatuh boom", "Transisi", "boom,jatuh,dentum")
def _():
    x = t(2); f = 60 * np.exp(-x * 1.2) + 30
    return lp(tone(f, 2) + noise(2) * .3 * expdecay(len(x), .08), 400) * expdecay(len(x), .6)


@sfx("bh_dentuman", "Dentuman sinematik", "Dramatis", "dentuman,sinematik,boom")
def _():
    x = t(3.5); f = 50 * np.exp(-x * .8) + 32
    return reverb(lp(tone(f, 3.5) * 1.0 + noise(3.5) * .5 * expdecay(len(x), .05), 900) * expdecay(len(x), 1.0), .3)


@sfx("bh_tegang", "Suasana tegang", "Dramatis", "tegang,misteri,suspense")
def _():
    x = t(4); y = sum(tone(NOTE(n) * (1 + .003 * np.sin(2 * np.pi * .3 * x)), 4, "saw") for n in (38, 39, 45))
    return lp(y, 900) * env(len(x), 1.0, 1.0) * .4


@sfx("bh_kejutan", "Kejutan", "Dramatis", "kejutan,kaget,dun dun")
def _():
    hit = lambda n: lp(sum(tone(NOTE(n + k), .6, "saw") for k in (0, 7, 12)), 1500) * expdecay(int(SR * .6), .25)
    return reverb(seq([hit(41), np.zeros(int(SR * .12)), hit(40), np.zeros(int(SR * .1)), np.concatenate([hit(37), np.zeros(int(SR * .8))])]), .3)


@sfx("bh_detak_jantung", "Detak jantung", "Dramatis", "jantung,deg degan,detak")
def _():
    beat = lambda: lp(tone(55, .15) * expdecay(int(SR * .15), .05), 200)
    one = seq([beat(), np.zeros(int(SR * .12)), beat() * .7, np.zeros(int(SR * .55))])
    return np.tile(one, 4)


@sfx("bh_jam_detik", "Jam berdetak", "Suasana", "jam,detik,waktu")
def _():
    tick = lambda f: hp(noise(.02), f) * expdecay(int(SR * .02), .004)
    one = seq([tick(3000), np.zeros(int(SR * .48)), tick(2200), np.zeros(int(SR * .48))])
    return np.tile(one, 4)


@sfx("bh_ketik", "Mengetik", "Suasana", "ketik,keyboard,menulis")
def _():
    out = np.zeros(int(SR * 2.5)); pos = 0
    while pos < len(out) - SR * .05:
        k = bp(noise(.03), 1500, 6000) * expdecay(int(SR * .03), .006) * rng.uniform(.5, 1)
        out[pos:pos + len(k)] += k; pos += int(SR * rng.uniform(.07, .18))
    return out


@sfx("bh_tepuk_tangan", "Tepuk tangan", "Reaksi", "tepuk tangan,applause,keren")
def _():
    total = 4.0; out = np.zeros(int(SR * total))
    for _ in range(900):
        s = rng.uniform(0, total - .05); c = bp(noise(.02), rng.uniform(800, 1500), rng.uniform(2500, 6000)) * expdecay(int(SR * .02), .005)
        i = int(SR * s); out[i:i + len(c)] += c * rng.uniform(.3, 1)
    return out * env(len(out), .3, 1.5)


@sfx("bh_sorak", "Sorak kecil", "Reaksi", "sorak,hore,yay")
def _():
    x = t(2.5); y = np.zeros(len(x))
    for _ in range(14):
        f0 = rng.uniform(200, 450); f = f0 * (1 + .25 * np.sin(np.linspace(0, np.pi, len(x)))) * (1 + .01 * np.sin(2 * np.pi * rng.uniform(4, 7) * x))
        y += bp(tone(f, 2.5, "saw"), 300, 3000) * rng.uniform(.3, 1)
    return y * env(len(x), .1, 1.0) + bp(noise(2.5), 400, 3000) * .2 * env(len(x), .1, 1.0)


@sfx("bh_ajaib", "Kilau ajaib", "Suasana", "ajaib,magic,berkilau")
def _():
    total = 2.2; out = np.zeros(int(SR * total))
    for i in range(22):
        b = bell(NOTE(rng.choice([84, 88, 91, 96, 100])), .6, .25) * .5
        s = int(SR * i * .07); out[s:s + len(b)] += b[:len(out) - s]
    return reverb(out, .35)


@sfx("bh_alarm", "Alarm", "Notifikasi", "alarm,peringatan,bahaya")
def _(): return lp(np.tile(seq([tone(880, .18, "square") * .3, tone(660, .18, "square") * .3]), 4), 4000)


@sfx("bh_kamera", "Jepret kamera", "Suasana", "foto,kamera,jepret")
def _():
    c1 = hp(noise(.03), 2000) * expdecay(int(SR * .03), .008)
    c2 = bp(noise(.06), 500, 4000) * expdecay(int(SR * .06), .02)
    return seq([c1, np.zeros(int(SR * .07)), c2])


@sfx("bh_drum_roll", "Drum roll", "Reaksi", "drum roll,pengumuman,menegangkan")
def _():
    total = 3.0; out = np.zeros(int(SR * total)); pos = 0
    while pos < SR * 2.6:
        h = bp(noise(.05), 150, 3500) * expdecay(int(SR * .05), .02) * (.4 + .6 * pos / (SR * 2.6))
        out[pos:pos + len(h)] += h; pos += int(SR * .045)
    crash = hp(noise(1.2), 3000) * expdecay(int(SR * 1.2), .4) * 1.2
    kick = lp(tone(np.linspace(120, 45, int(SR * .3)), .3), 300) * expdecay(int(SR * .3), .12) * 2
    out = out[:int(SR * 2.6)]
    return np.concatenate([out, mix(crash, kick)])


@sfx("bh_ta_da", "Ta-da", "Reaksi", "ta da,selesai,muncul")
def _():
    chord = lambda root, sec: sum(lp(tone(NOTE(root + k), sec, "saw"), 3000) for k in (0, 4, 7, 12)) * env(int(SR * sec), .01, sec * .6)
    return reverb(seq([chord(60, .15) * .5, np.zeros(int(SR * .05)), chord(67, 1.3) * .6]), .3)


# ------------------------------------------------------------------ musik latar
MUSIC = {}


def music(id, label, mood):
    def deco(fn):
        MUSIC[id] = dict(label=label, mood=mood, fn=fn)
        return fn
    return deco


def pad(notes, sec, bright=1500):
    x = t(sec)
    y = sum(tone(NOTE(n) * (1 + .002 * np.sin(2 * np.pi * (.2 + .05 * i) * x)), sec, "saw") for i, n in enumerate(notes))
    return lp(y, bright) * env(len(x), sec * .3, sec * .3) / len(notes)


def pluck(n, sec=.5, bright=3000):
    return lp(tone(NOTE(n), sec, "tri") + .3 * tone(NOTE(n) * 2, sec, "sine"), bright) * expdecay(int(SR * sec), sec / 4)


def kick():
    return lp(tone(np.linspace(140, 45, int(SR * .25)), .25), 400) * expdecay(int(SR * .25), .08)


def snare():
    return bp(noise(.18), 800, 6000) * expdecay(int(SR * .18), .05) * .5 + tone(190, .18) * expdecay(int(SR * .18), .04) * .3


def hat():
    return hp(noise(.05), 7000) * expdecay(int(SR * .05), .012) * .25


def place(track, x, sec):
    i = int(SR * sec)
    if i < len(track): track[i:i + len(x)] += x[:len(track) - i]


def song(bpm, bars, chords, melody_fn=None, drums=True, pad_bright=1500, swing=0.0):
    beat = 60 / bpm; bar = beat * 4; total = bars * bar
    out = np.zeros(int(SR * (total + 2)))
    for b in range(bars):
        ch = chords[b % len(chords)]
        place(out, pad([n - 12 for n in ch], bar + .5, pad_bright) * .55, b * bar)
        place(out, pluck(ch[0] - 24, bar * .9, 600) * .6, b * bar)
        if melody_fn: melody_fn(out, b, bar, beat, ch)
        if drums:
            for k in range(4):
                place(out, hat(), b * bar + k * beat + (swing * beat if k % 2 else 0))
                place(out, hat() * .6, b * bar + k * beat + beat / 2)
            place(out, kick(), b * bar); place(out, kick(), b * bar + 2.5 * beat)
            place(out, snare(), b * bar + beat); place(out, snare(), b * bar + 3 * beat)
    return out[:int(SR * total)]


def arp(out, b, bar, beat, ch, steps=8, octave=12, vol=.35):
    for i in range(steps):
        place(out, pluck(ch[i % len(ch)] + octave, beat, 3500) * vol, b * bar + i * bar / steps)


@music("bh_m_lofi", "Lo-fi santai", "Santai")
def _():
    C = [[57, 60, 64, 67], [53, 57, 60, 64], [55, 59, 62, 65], [52, 55, 59, 62]]
    y = song(78, 24, C, lambda o, b, bar, beat, ch: arp(o, b, bar, beat, ch, 4, 12, .25), True, 1100, .15)
    return lp(y, 5000) + lp(noise(len(y) / SR), 2500) * .01


@music("bh_m_ceria", "Ceria pagi", "Ceria")
def _():
    C = [[60, 64, 67], [55, 59, 62], [57, 60, 64], [53, 57, 60]]
    return song(112, 28, C, lambda o, b, bar, beat, ch: arp(o, b, bar, beat, ch, 8, 12, .3), True, 2500)


@music("bh_m_ibadah", "Pujian tenang", "Rohani")
def _():
    C = [[60, 64, 67, 71], [57, 60, 64, 67], [53, 57, 60, 64], [55, 59, 62, 67]]
    return reverb(song(66, 16, C, lambda o, b, bar, beat, ch: arp(o, b, bar, beat, ch, 4, 24, .15), False, 1300), .3)


@music("bh_m_misteri", "Misteri", "Dramatis")
def _():
    C = [[45, 48, 52], [44, 48, 51], [41, 45, 48], [40, 44, 47]]
    return reverb(song(70, 16, C, lambda o, b, bar, beat, ch: arp(o, b, bar, beat, ch, 6, 24, .12), False, 800), .4)


@music("bh_m_semangat", "Semangat", "Energik")
def _():
    C = [[57, 60, 64], [53, 57, 60], [48, 52, 55], [55, 59, 62]]
    return song(128, 32, C, lambda o, b, bar, beat, ch: arp(o, b, bar, beat, ch, 16, 12, .25), True, 3200)


@music("bh_m_ambient", "Ambient lembut", "Santai")
def _():
    C = [[48, 55, 62, 64], [45, 52, 59, 60], [41, 48, 55, 57], [43, 50, 57, 59]]
    return reverb(song(60, 12, C, None, False, 1000), .45)


def write(path, x):
    x = np.clip(x, -1, 1)
    st = stereo(x, .6) if x.ndim == 1 else x
    data = (st * 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(data.tobytes())


def encode(wav, out, kbps):
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "aac", "-b:a", f"{kbps}k", out], check=True)
    os.remove(wav)


catalog = []
for id, m in SFX.items():
    x = norm(m["fn"]()); wav = os.path.join(OUT, id + ".wav"); f = id + ".m4a"
    write(wav, x); encode(wav, os.path.join(OUT, f), 96)
    catalog.append(dict(id=id, kind="sfx", label=m["label"], mood=m["mood"], keywords=m["keywords"], file=f,
                        size=os.path.getsize(os.path.join(OUT, f)), seconds=round(len(x) / SR, 1)))
    print("sfx", id, catalog[-1]["size"])
for id, m in MUSIC.items():
    x = norm(m["fn"](), .8); fade = int(SR * 2); x[-fade:] *= np.linspace(1, 0, fade)
    wav = os.path.join(OUT, id + ".wav"); f = id + ".m4a"
    write(wav, x); encode(wav, os.path.join(OUT, f), 112)
    catalog.append(dict(id=id, kind="music", label=m["label"], mood=m["mood"], keywords="", file=f,
                        size=os.path.getsize(os.path.join(OUT, f)), seconds=round(len(x) / SR, 1)))
    print("music", id, catalog[-1]["size"])

json.dump({"version": 1, "license": "CC0 1.0 (domain publik), dibuat oleh Natara Studio", "items": catalog},
          open(os.path.join(OUT, "bahan.json"), "w"), ensure_ascii=False, indent=1)
print("selesai", len(catalog))
