"""Regroupe tous les trajets de docs/data en tronçons de référence."""
import glob, json, math

ECART_MAX = 5.0   # écart latéral maximal (m)
ANGLE_MAX = 0.5   # écart de direction maximal (radians)
CASE = 25.0       # grille pour accélérer la recherche (m)

refs, grille = [], {}
for fichier in sorted(glob.glob("docs/data/*.geojson")):
    with open(fichier, encoding="utf-8") as f:
        troncons = json.load(f)["features"]
    for t in troncons:
        p = t["properties"]
        dx, dy = p["x_fin"] - p["x_debut"], p["y_fin"] - p["y_debut"]
        x, y = p["x_debut"] + dx / 2, p["y_debut"] + dy / 2
        angle = math.atan2(dy, dx)
        i, j = int(x // CASE), int(y // CASE)
        proche, mini = None, ECART_MAX
        for di in (-1, 0, 1):
            for dj in (-1, 0, 1):
                for r in grille.get((i + di, j + dj), []):
                    ex, ey = x - r["x"], y - r["y"]
                    lateral = abs(ey * math.cos(r["angle"]) - ex * math.sin(r["angle"]))
                    long = abs(ex * math.cos(r["angle"]) + ey * math.sin(r["angle"]))
                    diff = abs(angle - r["angle"]) % math.pi
                    if long <= r["demi"] and lateral < mini and min(diff, math.pi - diff) < ANGLE_MAX:
                        proche, mini = r, lateral
        if proche is None:
            proche = {"x": x, "y": y, "angle": angle, "demi": math.hypot(dx, dy) / 2,
                      "geometrie": t["geometry"], "n": 0, "moy": 0.0, "pic": 0.0,
                      "pic_max": 0.0, "passages": set(), "qui": set(), "date": ""}
            refs.append(proche)
            grille.setdefault((i, j), []).append(proche)
        # moyenne pondérée : l'ancienne valeur compte n fois, la nouvelle une fois
        n = proche["n"]
        proche["moy"] = (proche["moy"] * n + p["acc_moy"]) / (n + 1)
        proche["pic"] = (proche["pic"] * n + p["acc_pic"]) / (n + 1)
        proche["n"] = n + 1
        proche["pic_max"] = max(proche["pic_max"], p["acc_pic"])
        proche["passages"].add((p["id_utilisateur"], p["date"][:13]))
        proche["qui"].add(p["id_utilisateur"])
        proche["date"] = max(proche["date"], p["date"])

sortie = [{"type": "Feature", "geometry": r["geometrie"], "properties": {
    "acc_moy": round(r["moy"], 3), "acc_pic": round(r["pic"], 3), "pic_max": round(r["pic_max"], 3),
    "nb_mesures": r["n"], "nb_passages": len(r["passages"]), "nb_utilisateurs": len(r["qui"]),
    "dernier": r["date"]}} for r in refs]
with open("docs/synthese.geojson", "w", encoding="utf-8") as f:
    json.dump({"type": "FeatureCollection", "features": sortie}, f)
print(len(sortie), "tronçons de synthèse")
