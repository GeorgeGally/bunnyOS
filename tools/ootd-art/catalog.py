"""Plain data for the wardrobe: no Blender in here, so bake.py can read it too.

Layer order (z, back to front): hair back 10, body 20, socks 30, shoes 40, bottom 50, top 60,
dress 62, outerwear 70, bag 80, head 90, face 95, hair front 120, glasses 123, earrings 125,
clip 130, hat 140.
"""

ANGLES = list(range(-20, 21, 5))

SWATCHES = {
    # ten curated colours, no free picker; cream and charcoal are the two neutrals
    "main": ["#FFF9E9", "#282633", "#F3D36B", "#DA6231", "#C9633F", "#FF3190", "#B7A1DB", "#8EC5E8", "#2D7F94", "#B8D964"],
    "hair": ["#543229", "#23212B", "#8A5232", "#D9A24E", "#C8642D", "#F28FB4", "#3FB1AA", "#A98BDB", "#6BA8E6", "#EFE7DC"],
    "skin": ["#FFDBC1", "#D9A06F", "#8A5A3C"],
}
PATTERNS = ["stripes", "dots", "hearts", "flowers"]

BASES = {
    "body": {"z": 20},
    "head": {"z": 90},
    "face": {"z": 95, "ids": ["dot", "sleepy", "wide"]},
    "hair": {"back_z": 10, "front_z": 120, "ids": ["bob", "long", "braids", "side_buns", "ponytail", "pigtails", "plaits", "curls"], "default_colour": "#23212B"},
}
DEFAULT_LOOK = {"name": "Pim", "hair": "bob", "face": "dot", "skin": 0, "hairColour": 1,
                "wear": ["top_hoodie_01", "bottom_skirt_pleat_01", "shoes_boots_chunky_01", "glasses_cat_01", "earrings_hoop_01", "bag_bucket_01"]}

# id, slot, z, default main, default trim, patternable, hides, tags
ITEMS = [
    dict(id="top_hoodie_01", slot="top", z=60, main="#FFF9E9", trim="#282633", pattern=True, hides=[], tags=["school", "cold"]),
    dict(id="outer_cardigan_01", slot="outer", z=70, main="#DA6231", trim="#FFF9E9", pattern=True, hides=["top"], tags=["cold", "school"]),
    dict(id="top_tee_01", slot="top", z=60, main="#F3D36B", trim="#FF3190", pattern=True, hides=[], tags=["school", "sun"]),
    dict(id="dress_pinafore_01", slot="dress", z=62, main="#8EC5E8", trim="#FFF9E9", pattern=True, hides=["bottom"], tags=["school", "party"]),
    dict(id="bottom_skirt_pleat_01", slot="bottom", z=50, main="#282633", trim="#282633", pattern=True, hides=[], tags=["school", "party"]),
    dict(id="bottom_trousers_wide_01", slot="bottom", z=50, main="#2D7F94", trim="#FFF9E9", pattern=True, hides=[], tags=["school", "picnic"]),
    dict(id="shoes_boots_chunky_01", slot="shoes", z=40, main="#FF3190", trim="#FF97BE", pattern=False, hides=[], tags=["rain", "cold"]),
    dict(id="shoes_sneakers_01", slot="shoes", z=40, main="#FFF9E9", trim="#C9633F", pattern=False, hides=[], tags=["school", "sun"]),
    dict(id="socks_striped_knee_01", slot="socks", z=30, main="#B7A1DB", trim="#FFF9E9", pattern=False, hides=[], tags=["school"]),
    dict(id="glasses_round_01", slot="glasses", z=123, main="#C9633F", trim="#FFF9E9", pattern=False, hides=[], tags=["school"], cover=False),
    dict(id="glasses_square_01", slot="glasses", z=123, main="#282633", trim="#FFF9E9", pattern=False, hides=[], tags=["sun"]),
    dict(id="glasses_cat_01", slot="glasses", z=123, main="#FF1590", trim="#FFF9E9", pattern=False, hides=[], tags=["sun"]),
    dict(id="bag_bucket_01", slot="bag", z=80, main="#282633", trim="#EEE8DC", pattern=False, hides=[], tags=["school", "picnic"]),
    dict(id="hat_cap_01", slot="head", z=140, main="#8EC5E8", trim="#FFF9E9", pattern=False, hides=[], tags=["sun"]),
    dict(id="earrings_hoop_01", slot="earrings", z=125, main="#FAD177", trim="#FFF9E9", pattern=False, hides=[], tags=["party"]),
    dict(id="clip_flower_01", slot="head", z=130, main="#FF3190", trim="#F3D36B", pattern=False, hides=[], tags=["party"]),
    # made for bunnyOS (more.py)
    dict(id="top_tank_heart_01", slot="top", z=60, main="#B8D964", trim="#FF3190", pattern=True, hides=[], tags=["sun"]),
    dict(id="top_longsleeve_01", slot="top", z=60, main="#8EC5E8", trim="#FFF9E9", pattern=True, hides=[], tags=["school", "cold"]),
    dict(id="top_puff_01", slot="top", z=60, main="#FFF9E9", trim="#FF3190", pattern=True, hides=[], tags=["party"]),
    dict(id="dress_tutu_01", slot="dress", z=62, main="#FF3190", trim="#F3D36B", pattern=True, hides=["bottom"], tags=["party"]),
    dict(id="dress_sun_01", slot="dress", z=62, main="#F3D36B", trim="#FFF9E9", pattern=True, hides=["bottom"], tags=["sun", "picnic"]),
    dict(id="shoes_rainboots_01", slot="shoes", z=40, main="#F3D36B", trim="#FFF9E9", pattern=False, hides=[], tags=["rain"]),
    dict(id="shoes_skates_01", slot="shoes", z=40, main="#B7A1DB", trim="#FF3190", pattern=False, hides=[], tags=["party"]),
    dict(id="shoes_maryjanes_01", slot="shoes", z=40, main="#E2324A", trim="#FFF9E9", pattern=False, hides=[], tags=["party", "school"]),
    dict(id="shoes_ballet_01", slot="shoes", z=40, main="#FFC3D3", trim="#FF97BE", pattern=False, hides=[], tags=["party"]),
    dict(id="shoes_cowboy_01", slot="shoes", z=40, main="#C77D4F", trim="#F3D36B", pattern=False, hides=[], tags=["sun", "picnic"]),
    dict(id="top_jersey_star_01", slot="top", z=60, main="#FF3190", trim="#FFF9E9", pattern=True, hides=[], tags=["school", "sun"]),
    dict(id="top_jumper_cloud_01", slot="top", z=60, main="#B7A1DB", trim="#FFF9E9", pattern=True, hides=[], tags=["cold"]),
    dict(id="top_ruffle_01", slot="top", z=60, main="#FF97BE", trim="#FFF9E9", pattern=True, hides=[], tags=["party", "sun"]),
    dict(id="bottom_skirt_tutu_01", slot="bottom", z=50, main="#FF97BE", trim="#FFF9E9", pattern=True, hides=[], tags=["party"]),
    dict(id="bottom_skirt_denim_01", slot="bottom", z=50, main="#6BA8E6", trim="#F3D36B", pattern=True, hides=[], tags=["school", "picnic"]),
    dict(id="bottom_skirt_tiers_01", slot="bottom", z=50, main="#DA6231", trim="#FFF9E9", pattern=True, hides=[], tags=["picnic", "sun"]),
    dict(id="bottom_skirt_bubble_01", slot="bottom", z=50, main="#B7A1DB", trim="#FF3190", pattern=True, hides=[], tags=["party"]),
    dict(id="bottom_skirt_maxi_01", slot="bottom", z=50, main="#2D7F94", trim="#F3D36B", pattern=True, hides=[], tags=["sun"]),
    dict(id="bottom_skirt_tulip_01", slot="bottom", z=50, main="#C9633F", trim="#F3D36B", pattern=True, hides=[], tags=["school", "cold"]),
    dict(id="bag_heart_01", slot="bag", z=80, main="#FF3190", trim="#F3D36B", pattern=False, hides=[], tags=["party"]),
    dict(id="bag_tote_01", slot="bag", z=80, main="#FFF9E9", trim="#2D7F94", pattern=False, hides=[], tags=["school", "picnic"]),
    dict(id="bag_bunny_01", slot="bag", z=80, main="#FFF9E9", trim="#282633", pattern=False, hides=[], tags=["school"]),
]

# What the child sees: one chip per category. The side arrows step through the category's options
# (hair styles, faces, or the items in its slots, with a "none" step when nothing is required).
# Tapping the figure opens colours (and patterns where the item allows them).
CATEGORIES = [
    {"id": "hair", "icon": "hair", "slots": ["hair"]},
    {"id": "face", "icon": "face", "slots": ["face"]},
    {"id": "tops", "icon": "top", "slots": ["top", "dress", "outer"]},
    {"id": "bottoms", "icon": "bottom", "slots": ["bottom"]},
    {"id": "socks", "icon": "socks", "slots": ["socks"]},
    {"id": "shoes", "icon": "shoe", "slots": ["shoes"]},
    {"id": "glasses", "icon": "glasses", "slots": ["glasses"]},
    {"id": "head", "icon": "hat", "slots": ["head"]},
    {"id": "ears", "icon": "ears", "slots": ["earrings"]},
    {"id": "bag", "icon": "bag", "slots": ["bag"]},
]
