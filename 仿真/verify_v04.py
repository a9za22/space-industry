"""v0.4 候选参数整套预仿真：输出可直接写入方案的数据。"""
import json, sys

from sim_v03 import fault, steady, self_suff, cold, Sim

V04 = {"P_s": 60, "smelt_curve": [(62, 0), (70, 1), (84, 1), (88, 0.95), (96, 0.40)]}
out = {}
print("## steady (stagger beds), 600-900 s")
for i in range(11):
    u = i / 10
    s = steady(u, **V04)
    print(f"u={u:.1f} TS={s['TS']} TG={s['TG']} [{s['TG_min']},{s['TG_max']}] rs={s['rate_s']} rc={s['rate_c']} resid={s['residual']}")
print("## steady synchronized beds")
for u in (0.3, 0.4, 0.5):
    s = steady(u, stagger=False, **V04)
    print(f"u={u:.1f} TS={s['TS']} TG={s['TG']} [{s['TG_min']},{s['TG_max']}]")
print("## fault (stagger / sync)")
for u in (0.3, 0.4, 0.5, 0.6):
    for st in (True, False):
        f = fault(u, stagger=st, **V04)
        print(f"u={u:.1f} stagger={st} norm={f['TG_norm']} normmax={f['TG_norm_max']} TS={f['TS_norm']} rs={f['rate_s_norm']} "
              f"idle_after={f['idle_after_stop_s']} peak90={f['TG_max_90s']} first>43={f['first_over43_s']} longest={f['longest_over43_s']} robust={f['robust']}")
print("## cold tutorial: closed until 240 s then 40%, 6 coal")
print(cold(6, lambda t: 0.0 if t < 240 else 0.4, **V04))
print("## T04 40% from start")
for c in (1, 2, 3):
    print(cold(c, lambda t: 0.4, **V04))
print("## self-sufficiency (2 smelters, 2 greenhouse dryers, start 3 coal, remaining coal removed at first brick ignition)")
for beds in (15, 16, 18):
    for u in (0.4, 0.5):
        print(self_suff(beds, 2, u, remove_coal=True, **V04))
print("## self-suff brick 24 s sensitivity, 12/16 beds")
for beds in (10, 12, 16):
    print(self_suff(beds, 2, 0.4, remove_coal=True, brick_s=24, **V04))
# 热惯性
print("## tau", {"S_closed": round(120 / 4.64, 1), "S_40": round(120 / (4.64 + 5.6), 1), "G_40": round(120 / (8.64 + 5.6), 1)})
# 闭栅最高温，用于核对 150°C 闷火阈值不干扰 §7
s = Sim(u=0.0, **V04); s.run(900); print("## closed grille T_S at 900 s", round(s.T_S, 2))
s = Sim(u=0.0, ore_sched=lambda t, sim: False, **V04); s.run(900); print("## closed, no ore T_S", round(s.T_S, 2))
print("## Cross-check v0.3 and implicit v0.4")
for u in (0.3, 0.4, 0.5, 0.6):
    for stagger in (True, False):
        for label, params in (("v03", {}), ("implicit", dict(V04, implicit=True))):
            f = fault(u, stagger=stagger, **params)
            print(label, u, stagger, *(f[key] for key in ("TG_norm", "TG_norm_max", "TG_max_90s", "first_over43_s", "longest_over43_s", "robust")))
            if label == "implicit" and u == 0.4:
                assert f["robust"]
for beds in (15, 18):
    result = self_suff(beds, 2, 0.4, remove_coal=True, implicit=True, **V04)
    print(result)
    assert result["pass"]
