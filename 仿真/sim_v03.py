"""按《空间工业：初燃》Demo v0.3 §4–§7 规则实现的双房逐子步仿真（审计用）。

只模拟 §7 双房：冶炼室 S（炉芯 + n 台冶炼台）与温室 G（苗床 + 烘干台），单墙直连格栅。
规则：C=1.2V、四子步/秒、快照温度、整批锁料、空闲不吸热、压块优先、物流固定延迟。
"""
import json, math, sys

SMELT = [(65, 0), (72, 1), (84, 1), (88, 0.95), (96, 0.40)]
DRY = [(35, 0), (38, 0.9), (43, 0.9), (48, 1.8), (62, 1.8), (68, 0)]
CROP = [(20, 0.25), (35, 0.65), (38, 1), (43, 1), (46, 0.7), (48, 0)]


def interp(pts, T):
    if T <= pts[0][0]:
        return pts[0][1]
    if T >= pts[-1][0]:
        return pts[-1][1]
    for (t0, v0), (t1, v1) in zip(pts, pts[1:]):
        if t0 <= T <= t1:
            return v0 + (v1 - v0) * (T - t0) / (t1 - t0)
    return pts[-1][1]


class Sim:
    def __init__(self, u=0.4, n_s=2, P_s=35.0, n_beds=6, n_dry=1, V_S=100, V_G=100,
                 G_S=4.64, G_G=8.64, burner=540.0, coal=None, brick_s=16.0, coal_s=80.0,
                 dry_s=24.0, dry_P=15.0, smelt_s=20.0, stagger=False, cpv=1.2,
                 wheat_delay=2.0, brick_delay=1.0, light=1.0, grille_sched=None,
                 ore_sched=None, coal_cut_at=None, smelt_curve=None, dry_curve=None,
                 crop_curve=None, crop_warn=(43, 42), implicit=False):
        self.smelt_curve = smelt_curve or SMELT; self.dry_curve = dry_curve or DRY
        self.crop_curve = crop_curve or CROP; self.crop_warn = crop_warn
        self.implicit = implicit
        self.u = u; self.n_s = n_s; self.P_s = P_s; self.n_beds = n_beds; self.n_dry = n_dry
        self.C_S = cpv * V_S; self.C_G = cpv * V_G; self.G_S = G_S; self.G_G = G_G
        self.burner = burner; self.coal = math.inf if coal is None else coal
        self.brick_s = brick_s; self.coal_s = coal_s; self.dry_s = dry_s; self.dry_P = dry_P
        self.smelt_s = smelt_s; self.light = light
        self.wheat_delay = wheat_delay; self.brick_delay = brick_delay
        self.grille_sched = grille_sched; self.ore_sched = ore_sched; self.coal_cut_at = coal_cut_at
        self.t = 0.0; self.dt = 0.25
        self.E_S = 0.0; self.E_G = 0.0
        self.smelters = [None] * n_s           # 进度 0..1 或 None
        self.beds = [(i / n_beds if stagger else 0.0) for i in range(n_beds)]
        self.dryers = [None] * n_dry
        self.wheat_buf = 0                       # 烘干台共享入口缓冲（漏斗汇流）
        self.transit = []                        # (到达时间, 类型)
        self.brick_slot = 0
        self.fuel_left = 0.0; self.fuel_type = None
        # 统计
        self.ingots = 0; self.batches = 0; self.wheat_made = 0; self.bricks_made = 0
        self.bricks_burned_s = 0.0; self.coal_burned_s = 0.0; self.off_s = 0.0
        self.ev = {}; self.log = []
        self.ore_on = True
        self.heat_in = 0.0; self.heat_env = 0.0; self.heat_proc = 0.0
        self.warn = {"crop": False, "smelt": False, "dry": False}
        self.toggles = {"crop": 0, "smelt": 0, "dry": 0}

    @property
    def T_S(self):
        return 20 + self.E_S / self.C_S

    @property
    def T_G(self):
        return 20 + self.E_G / self.C_G

    def mark(self, k):
        if k not in self.ev:
            self.ev[k] = round(self.t, 2)

    def burn(self, dt):
        """返回本子步炉芯放热，按实际燃烧时长分段。"""
        heat = 0.0; rem = dt
        while rem > 1e-12:
            if self.fuel_left <= 1e-12:
                if self.brick_slot > 0:
                    self.brick_slot -= 1; self.fuel_left = self.brick_s; self.fuel_type = "brick"
                    self.mark("first_brick_burn")
                elif self.coal >= 1:
                    self.coal -= 1; self.fuel_left = self.coal_s; self.fuel_type = "coal"
                else:
                    self.fuel_type = None; self.off_s += rem; break
            use = min(rem, self.fuel_left)
            self.fuel_left -= use; rem -= use; heat += self.burner * use
            if self.fuel_type == "brick":
                self.bricks_burned_s += use
            else:
                self.coal_burned_s += use
        return heat

    def warn_update(self, TS, TG):
        def upd(k, on, off):
            if not self.warn[k] and on:
                self.warn[k] = True; self.toggles[k] += 1
            elif self.warn[k] and off:
                self.warn[k] = False
        upd("crop", TG > self.crop_warn[0], TG <= self.crop_warn[1])
        upd("smelt", TS >= 96, TS <= 93)
        upd("dry", TG >= 70, TG <= 66)

    def step(self):
        dt = self.dt
        if self.grille_sched:
            self.u = self.grille_sched(self.t)
        if self.ore_sched:
            self.ore_on = self.ore_sched(self.t, self)
        if self.coal_cut_at is not None and self.t >= self.coal_cut_at and self.coal == math.inf:
            self.coal = 0
        # 物流到达
        keep = []
        for at, kind in self.transit:
            if at <= self.t:
                if kind == "wheat":
                    self.wheat_buf += 1
                else:
                    self.brick_slot += 1
            else:
                keep.append((at, kind))
        self.transit = keep
        TS, TG = self.T_S, self.T_G  # 快照
        q_burn = self.burn(dt)
        # 冶炼
        rs = interp(self.smelt_curve, TS); q_sm = 0.0
        for i in range(self.n_s):
            if self.smelters[i] is None and self.ore_on:
                self.smelters[i] = 0.0
            p = self.smelters[i]
            if p is not None and rs > 0:
                inc = dt * rs / self.smelt_s
                frac = min(1.0, (1 - p) / inc) if inc > 0 else 0
                q_sm += self.P_s * rs * dt * frac
                p += inc * frac
                if p >= 1 - 1e-9:
                    self.smelters[i] = None; self.ingots += 3; self.batches += 1
                    self.mark("first_ingot")
                else:
                    self.smelters[i] = p
        # 作物
        rc = interp(self.crop_curve, TG) * self.light
        for i in range(self.n_beds):
            self.beds[i] += dt * rc / 60.0
            if self.beds[i] >= 1:
                self.beds[i] -= 1; self.wheat_made += 1
                self.transit.append((self.t + self.wheat_delay, "wheat")); self.mark("first_wheat")
        # 烘干
        rd = interp(self.dry_curve, TG); q_dr = 0.0
        for i in range(self.n_dry):
            if self.dryers[i] is None and self.wheat_buf >= 4:
                self.wheat_buf -= 4; self.dryers[i] = 0.0
            p = self.dryers[i]
            if p is not None and rd > 0:
                inc = dt * rd / self.dry_s
                frac = min(1.0, (1 - p) / inc)
                q_dr += self.dry_P * rd * dt * frac
                p += inc * frac
                if p >= 1 - 1e-9:
                    self.dryers[i] = None; self.bricks_made += 1
                    self.transit.append((self.t + self.brick_delay, "brick")); self.mark("first_brick")
                else:
                    self.dryers[i] = p
        # 热量（同一快照）
        g = 14.0 * self.u
        if self.implicit:
            # 两房后向欧拉，未知量是相对环境的末温升。
            b = dt * g
            a = self.C_S + self.G_S * dt + b
            c = self.C_G + self.G_G * dt + b
            x = self.E_S + q_burn - q_sm
            y = self.E_G - q_dr
            det = a * c - b * b
            TS = 20 + (c * x + b * y) / det
            TG = 20 + (b * x + a * y) / det
        q_x = g * (TS - TG) * dt
        l_S = self.G_S * (TS - 20) * dt; l_G = self.G_G * (TG - 20) * dt
        self.E_S += q_burn - l_S - q_sm - q_x
        self.E_G += q_x - l_G - q_dr
        self.heat_in += q_burn; self.heat_env += l_S + l_G; self.heat_proc += q_sm + q_dr
        if self.T_S >= 96:
            self.mark("first_overheat")
        self.t += dt
        self.warn_update(self.T_S, self.T_G)
        self.log.append((self.t, self.T_S, self.T_G, rs, rc, len([s for s in self.smelters if s is not None])))

    def run(self, until):
        while self.t < until - 1e-9:
            self.step()

    def residual(self):
        return (self.E_S + self.E_G) - (self.heat_in - self.heat_env - self.heat_proc)

    def reserve(self):
        """§4.5 储备折算（可燃秒）。"""
        r = (self.fuel_left if self.fuel_type == "brick" else 0.0)
        r += self.brick_s * (self.brick_slot + sum(1 for _, k in self.transit if k == "brick"))
        w = self.wheat_buf + sum(1 for _, k in self.transit if k == "wheat")
        w += sum(4 for d in self.dryers if d is not None)
        w += sum(self.beds)
        return r + (self.brick_s / 4) * w


def window(log, t0, t1):
    return [x for x in log if t0 < x[0] <= t1]


def steady(u, **kw):
    s = Sim(u=u, stagger=kw.pop("stagger", True), **kw)
    s.run(900)
    w = window(s.log, 600, 900)
    tg = [x[2] for x in w]; ts = [x[1] for x in w]
    return {
        "u": u, "TS": round(sum(ts) / len(ts), 2), "TG": round(sum(tg) / len(tg), 2),
        "TG_min": round(min(tg), 2), "TG_max": round(max(tg), 2),
        "rate_s": round(sum(x[3] for x in w) / len(w), 3), "rate_c": round(sum(x[4] for x in w) / len(w), 3),
        "over43_frac": round(sum(1 for v in tg if v > 43) / len(tg), 3),
        "residual": round(s.residual(), 6),
    }


def fault(u, settle=900, obs=90, **kw):
    """§2.1 断矿：稳态后停供，两台都空闲时开始计时。"""
    stagger = kw.pop("stagger", True)
    warn = kw.get("crop_warn", (43, 42))[0]
    state = {"stop": settle}

    def ore(t, sim):
        return t < state["stop"]
    s = Sim(u=u, stagger=stagger, ore_sched=ore, **kw)
    s.run(settle)
    w = window(s.log, settle - 300, settle)
    tg_norm = sum(x[2] for x in w) / len(w)
    tg_norm_max = max(x[2] for x in w)
    ts_norm = sum(x[1] for x in w) / len(w)
    rs_norm = sum(x[3] for x in w) / len(w)
    t0 = None
    while s.t < settle + 200:
        s.step()
        if all(v is None for v in s.smelters):
            t0 = s.t; break
    s.run(t0 + obs)
    w2 = window(s.log, t0, t0 + obs)
    run = best = 0.0; first = None
    for x in w2:
        if x[2] > warn:
            run += s.dt; best = max(best, run)
            if first is None:
                first = x[0] - t0
        else:
            run = 0.0
    return {
        "u": u, "TG_norm": round(tg_norm, 2), "TG_norm_max": round(tg_norm_max, 2),
        "TS_norm": round(ts_norm, 2), "rate_s_norm": round(rs_norm, 3),
        "idle_after_stop_s": round(t0 - settle, 2),
        "TG_max_90s": round(max(x[2] for x in w2), 2), "TG_end_90s": round(w2[-1][2], 2),
        "first_over43_s": None if first is None else round(first, 2),
        "longest_over43_s": best,
        "qualifies": (38 <= tg_norm and tg_norm_max <= warn and best >= 10),
        "robust": (38 <= tg_norm and tg_norm_max <= warn - 0.8 and best >= 10
                   and max(x[2] for x in w2) >= warn + 1),
    }


def cold(coal, u_sched, until=1200, **kw):
    s = Sim(coal=coal, grille_sched=u_sched, **kw)
    s.run(until)
    return {"coal": coal, **s.ev, "ingots": s.ingots, "bricks_made": s.bricks_made,
            "off_s": s.off_s, "brick_burn_s": s.bricks_burned_s}


def self_suff(n_beds, n_dry, u, start_coal=3, dur=600, remove_coal=False, **kw):
    s = Sim(u=u, n_beds=n_beds, n_dry=n_dry, coal=start_coal, **kw)
    snap = None
    coal_left_at_snap = None
    while s.t < 3600:
        s.step()
        # 压块优先时启动煤可能永远用不完：首块压块接火即取出剩余煤并取快照
        if snap is None and (s.coal == 0 or remove_coal) and s.fuel_type == "brick" and "first_brick_burn" in s.ev:
            coal_left_at_snap = s.coal; s.coal = 0
            snap = {"t": s.t, "res": s.reserve(), "batches": s.batches, "off": s.off_s}
        if snap and s.t >= snap["t"] + dur:
            break
    if not snap:
        return {"beds": n_beds, "dry": n_dry, "u": u, "result": "从未在断煤后点燃压块", "off_s": s.off_s}
    w = window(s.log, snap["t"], snap["t"] + dur)
    return {
        "beds": n_beds, "dry": n_dry, "u": u, "snap_t": round(snap["t"], 1), "coal_removed": coal_left_at_snap,
        "batches": s.batches - snap["batches"], "flameout_s": round(s.off_s - snap["off"], 2),
        "reserve_start": round(snap["res"], 1), "reserve_end": round(s.reserve(), 1),
        "TS": round(sum(x[1] for x in w) / len(w), 1), "TG": round(sum(x[2] for x in w) / len(w), 1),
        "pass": (s.batches - snap["batches"] >= 48 and s.off_s - snap["off"] == 0 and s.reserve() + 1e-8 >= snap["res"]),
    }


if __name__ == "__main__":
    out = {}
    us = [i / 10 for i in range(11)]
    out["steady_v03"] = [steady(u) for u in us]
    out["steady_v03_sync_beds"] = [steady(u, stagger=False) for u in (0.3, 0.4)]
    out["fault_v03"] = [fault(u) for u in us[1:8]]
    # 冶炼台功率敏感性：寻找能让 ≥2 个相邻档位合格的口径
    sweep = {}
    for P in (35, 50, 60, 70, 80):
        sweep[P] = [fault(u, P_s=P) for u in us[1:9]]
    out["fault_sweep_Ps"] = {P: [(r["u"], r["TG_norm"], r["TG_norm_max"], r["TS_norm"], r["rate_s_norm"], r["longest_over43_s"], r["qualifies"]) for r in v] for P, v in sweep.items()}
    # 冷启动：§2.1 教学（先关闭，240 s 开到 40%）与 T04（40% 起步，1/2/3 煤）
    out["cold_tutorial"] = cold(6, lambda t: 0.0 if t < 240 else 0.4)
    out["cold_T04"] = [cold(c, lambda t: 0.4) for c in (1, 2, 3)]
    out["time_constants_s"] = {"S_closed": round(120 / 4.64, 1), "S_40": round(120 / (4.64 + 5.6), 1), "G_40": round(120 / (8.64 + 5.6), 1)}
    # 自给挑战可行性
    ss = []
    for beds, dry in ((15, 2), (16, 2), (18, 2), (20, 2)):
        for u in (0.3, 0.4, 0.5):
            ss.append(self_suff(beds, dry, u))
    out["self_suff_v03"] = ss
    json.dump(out, sys.stdout, ensure_ascii=False, indent=1)
