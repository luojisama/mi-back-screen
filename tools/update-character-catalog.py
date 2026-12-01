"""Build the offline model index from the Wiki HTML, a GitHub tree, and Schale DB names."""

import argparse
import hashlib
import json
import re
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import quote, unquote, urlsplit


CDN_PREFIX = "/gh/lihaohong6/BlueArchiveModels@main/"
LEGACY_IDS = {
    "Arisu.glb": "AL01",
    "Arisu (Battle).glb": "AL02",
    "Arisu (Battle) (Carrier).glb": "AL03",
    "Arisu (Battle) (Scenario).glb": "AL04",
    "Arisu (Maid).glb": "AL05",
    "Yuuka.glb": "YK01",
    "Yuuka (Pajama).glb": "YK02",
    "Yuuka (Sportswear).glb": "YK03",
    "Kei.glb": "KY01",
    "Kei (Carrier 2).glb": "KY02",
    "Kei (Carrier).glb": "KY03",
    "Kei (Prototype).glb": "KY04",
    "Kei (Scenario 1).glb": "KY05",
    "Kei (Scenario 2).glb": "KY06",
    "Toki.glb": "TK01",
    "Toki (Battle).glb": "TK02",
    "Toki (Battle) (Scenario).glb": "TK03",
    "Toki (Bunny Girl).glb": "TK04",
    "Toki (Cafe).glb": "TK05",
    "Hina.glb": "HI01",
    "Hina (Dress).glb": "HI02",
    "Hina (Swimsuit).glb": "HI03",
    "Shiroko.glb": "SH01",
    "Shiroko (Riding).glb": "SH02",
    "Shiroko (Swimsuit).glb": "SH03",
    "Shiroko＊Terror.glb": "ST01",
}
NAMES = {"Arisu": "爱丽丝", "Kei": "凯伊", "Material_Development_Club_Member": "材料开发部部员"}
PATH_ALIASES = {"Arisu": "aris"}
VARIANTS = {
    "Default": "默认", "Swimsuit": "泳装", "New Year": "新年", "Dress": "礼服",
    "Battle": "武装", "Bunny Girl": "兔女郎", "Band": "乐队", "School Uniform": "校服",
    "Maid": "女仆", "Hot Spring": "温泉", "Sportswear": "体操服", "Camping": "露营",
    "Cheerleader": "啦啦队", "Pajama": "睡衣", "Idol": "偶像", "Christmas": "圣诞",
    "Part-Timer": "打工", "Qipao": "旗袍", "Cut-in": "演出", "Guide": "导游",
    "Magical": "魔法少女", "Casual": "便服", "Carrier": "载具", "Carrier 2": "载具 2",
    "Prototype": "原型", "Scenario": "剧情", "Scenario 1": "剧情 1", "Scenario 2": "剧情 2",
    "Special": "特殊", "No Weapon": "无武器", "Cafe": "咖啡厅", "Riding": "骑行",
    "Kid": "幼年", "1": "1", "2": "2",
}
VARIANT_ALIASES = {
    "Bunny Girl": ["兔女", "邦妮", "Bunny"],
    "Maid": ["女仆装", "女仆服"],
    "Sportswear": ["运动服", "体操", "运动", "Track", "Gym"],
    "Swimsuit": ["水着", "泳衣", "水", "Summer"],
    "Battle": ["战斗", "武装版", "Armed"],
    "Riding": ["单车", "自行车", "Cycling"],
    "Pajama": ["睡衣版", "Pajamas"],
}


class WikiModels(HTMLParser):
    def __init__(self):
        super().__init__()
        self.heading = None
        self.models = []

    def handle_starttag(self, tag, attributes):
        attrs = dict(attributes)
        if tag == "h2":
            self.heading = attrs.get("id")
        if tag == "div" and "model-viewer" in attrs.get("class", "").split() and attrs.get("data-models"):
            if not self.heading:
                raise ValueError("Model viewer without a character heading")
            self.models.extend((self.heading, item) for item in json.loads(attrs["data-models"]))


def normalized_path(value):
    return re.sub(r"[^a-z0-9]", "", value.lower())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("wiki", "tree", "english", "chinese", "output"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    source = WikiModels()
    source.feed(args.wiki.read_text(encoding="utf-8-sig"))
    tree = json.loads(args.tree.read_text(encoding="utf-8-sig"))
    if tree.get("truncated") or not source.models:
        raise ValueError("Incomplete source directory")
    entries = {item["path"]: item for item in tree["tree"] if item["type"] == "blob"}
    english = json.loads(args.english.read_text(encoding="utf-8-sig"))
    chinese = json.loads(args.chinese.read_text(encoding="utf-8-sig"))
    by_path = {normalized_path(row["PathName"]): key for key, row in english.items()}
    rows = []
    paths = set()
    for heading, item in source.models:
        uri = urlsplit(item["src"])
        if uri.scheme != "https" or uri.netloc != "cdn.jsdelivr.net" or not uri.path.startswith(CDN_PREFIX):
            raise ValueError(f"Unexpected asset source: {item['src']}")
        path = unquote(uri.path.removeprefix(CDN_PREFIX))
        if not path.endswith(".glb") or path in paths or path not in entries:
            raise ValueError(f"Unexpected model path: {path}")
        paths.add(path)
        blob = entries[path]
        english_name = heading.replace("_", " ")
        key = by_path.get(normalized_path(PATH_ALIASES.get(heading, heading)))
        local = chinese.get(key, {})
        international = english.get(key, {})
        localized_name = NAMES.get(heading, local.get("Name", english_name))
        variant = item["name"]
        parts = variant.split(" / ")
        variant_zh = " · ".join(VARIANTS.get(part, part) for part in parts)
        aliases = {
            local.get("Name", ""), local.get("PersonalName", ""),
            local.get("FamilyName", "") + local.get("PersonalName", ""),
            international.get("Name", ""),
            " ".join(filter(None, (international.get("FamilyName"), international.get("PersonalName")))),
        }
        if heading == "Arisu":
            aliases.update(("Aris", "天童爱丽丝", "爱丽丝"))
        identity = LEGACY_IDS.get(path) or "wiki-" + hashlib.sha256(path.encode()).hexdigest()[:16]
        outfit_aliases = {alias for part in parts for alias in VARIANT_ALIASES.get(part, [])}
        if identity == "TK01":
            outfit_aliases.update(("女仆", "女仆装", "Maid"))
        rows.append({
            "id": identity, "name": localized_name, "nameEn": english_name, "variant": variant,
            "variantZh": variant_zh, "path": quote(path), "bytes": blob["size"], "gitBlob": blob["sha"],
            "aliases": sorted(aliases - {"", localized_name, english_name}),
            "variantAliases": sorted(outfit_aliases),
        })
    rows.sort(key=lambda item: item["id"] != "KY01")
    args.output.write_text(json.dumps({"revision": tree["sha"], "models": rows}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"{len(rows)} models, {len({row['nameEn'] for row in rows})} characters, {tree['sha']}")


if __name__ == "__main__":
    main()
