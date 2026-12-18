#!/usr/bin/env python3
"""Let the bunnyOS app choose the watch face: copy the face's own scenes into the app-choice complication slot.

A Watch Face Format face can read a complication's number only inside that complication's slot. So the face carries a
full-size slot, hidden from the system editor, bound to com.bunnyos.faces.FaceChoiceService. Its ranged value is the
face chosen in the app: 1..N draws that scene over everything else. The system picker's choice shows only while
the app has not answered. The end of its range carries the app's system colour as 100 + the colour's number, so inside the
slot every "colour" setting is replaced by that number: a face chosen in the app always wears the app's colour. The start
of the range carries the Friend chosen in the app, as minus its place in the face's own "friend" options, so the Friend on
such a face is the app's one.

The scenes are written once, in the "awake" and "ambient" groups of watchface.xml. This script rebuilds the slot
between "<!-- choice:slot begin -->" and "<!-- choice:slot end -->" from them. Run it after changing any scene
(generate-watchface-styles.py runs it too). The numbers follow the order of the "mode" options, which must match
FaceChoice in the app; FaceChoiceTest checks both.

Usage: tools/generate-face-choice.py
"""
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
XML = os.path.join(ROOT, "watchface/src/main/res/raw/watchface.xml")
BEGIN, END = "<!-- choice:slot begin -->", "<!-- choice:slot end -->"
FULL = 'x="0" y="0" width="450" height="450"'
# The slot is clipped to a soft-edged circle, so it reaches past the screen: at 450 the face beneath showed as a thin ring.
OVER = 8
WIDE = 'x="0" y="0" width="%d" height="%d"' % (450 + 2 * OVER, 450 + 2 * OVER)
COLOUR_BASE = 100
PROVIDER = "com.bunnyos/com.bunnyos.faces.FaceChoiceService"


def app_colour(scene):
    """The scene with every "colour" setting read from the app's number instead; colour 0 is also the fallback."""
    def swap(m):
        options = re.findall(r'<ListOption id="c(\d+)">\n(.*?)\n[ ]*</ListOption>', m.group(2), re.S)
        pad = m.group(1)
        out = ["<Condition>", "    <Expressions>"]
        out += ['        <Expression name="colour_%s"><![CDATA[[COMPLICATION.RANGED_VALUE_MAX] == %d]]></Expression>' % (i, COLOUR_BASE + int(i))
                for i, _ in options[1:]]
        out.append("    </Expressions>")
        out += ['    <Compare expression="colour_%s">%s</Compare>' % (i, body.strip()) for i, body in options[1:]]
        out += ["    <Default>%s</Default>" % options[0][1].strip(), "</Condition>"]
        return "\n".join(pad + l for l in out)
    return re.sub(r'([ ]*)<ListConfiguration id="colour">\n(.*?)\n[ ]*</ListConfiguration>', swap, scene, flags=re.S)


def app_friend(scene, animals):
    """The scene with every "friend" setting read from the app's number instead; the first animal is also the fallback."""
    def swap(m):
        pad = m.group(1)
        options = dict(re.findall(r'\n%s    <ListOption id="(\w+)">\n(.*?)\n%s    </ListOption>' % (pad, pad), "\n" + m.group(2), re.S))
        if list(options) != animals:
            sys.exit("a friend setting lists %s, not %s" % (list(options), animals))
        out = ["<Condition>", "    <Expressions>"]
        out += ['        <Expression name="friend_%s"><![CDATA[[COMPLICATION.RANGED_VALUE_MIN] + %d == 0]]></Expression>' % (a, k)
                for k, a in enumerate(animals) if k]
        out.append("    </Expressions>")
        for a in animals[1:]:
            out += ['    <Compare expression="friend_%s">' % a, options[a], "    </Compare>"]
        out += ["    <Default>", options[animals[0]], "    </Default>", "</Condition>"]
        return "\n".join(l if l.startswith(pad) else pad + l for l in out)
    return re.sub(r'([ ]*)<ListConfiguration id="friend">\n(.*?)\n\1</ListConfiguration>', swap, scene, flags=re.S)


def scenes(xml, group, animals):
    """The {mode: scene lines} of one top-level group, with the parts the slot does not need taken out."""
    start = xml.index('        <Group name="%s"' % group)
    body = xml[start:xml.index("\n        </Group>", start)]
    found = re.findall(r'\n {16}<ListOption id="(\w+)">\n(.*?)\n {16}</ListOption>', body, re.S)
    out = {}
    for mode, scene in found:
        # the slot's own tap action opens bunnyOS
        scene = re.sub(r'\n[ ]*<Group name="open_app"[^>]*>\s*<Launch [^>]*/>\s*</Group>', "", scene)
        scene = app_friend(app_colour(re.sub(r"\n?[ ]*<!--.*?-->", "", scene, flags=re.S)), animals)
        lines = scene.strip("\n").split("\n")
        margin = min(len(l) - len(l.lstrip()) for l in lines if l.strip())
        out[mode] = [l[margin:] for l in lines]
    return out


def condition(modes, parts):
    lines = ["<Condition>", "    <Expressions>"]
    for i, mode in enumerate(modes, 1):
        lines.append('        <Expression name="app_%s"><![CDATA[[COMPLICATION.RANGED_VALUE_VALUE] == %d]]></Expression>' % (mode, i))
    lines.append("    </Expressions>")
    for mode in modes:
        lines += ['    <Compare expression="app_%s">' % mode,
                  # covers the picker's scene underneath
                  '        <PartDraw %s><Rectangle %s><Fill color="#ff000000" /></Rectangle></PartDraw>' % (WIDE, WIDE),
                  '        <Group name="app_scene" x="%d" y="%d" width="450" height="450">' % (OVER, OVER)] + ["            " + l for l in parts[mode]] + ["        </Group>", "    </Compare>"]
    return lines + ["</Condition>"]


def slot(xml):
    modes = re.findall(r'<ListOption id="(\w+)"', xml[xml.index('<ListConfiguration id="mode"'):xml.index("</ListConfiguration>")])
    friends = xml.index('<ListConfiguration id="friend"')
    animals = re.findall(r'<ListOption id="(\w+)"', xml[friends:xml.index("</ListConfiguration>", friends)])
    awake, ambient = scenes(xml, "awake", animals), scenes(xml, "ambient", animals)
    for name, found in (("awake", awake), ("ambient", ambient)):
        if list(found) != modes:
            sys.exit("the %s scenes %s do not match the modes %s" % (name, list(found), modes))
    out = ['<ComplicationSlot slotId="2" supportedTypes="RANGED_VALUE EMPTY" isCustomizable="FALSE" x="%d" y="%d" width="%d" height="%d">'
           % (-OVER, -OVER, 450 + 2 * OVER, 450 + 2 * OVER),
           '    <BoundingBox %s />' % WIDE,
           '    <DefaultProviderPolicy primaryProvider="%s"' % PROVIDER,
           '        primaryProviderType="RANGED_VALUE" defaultSystemProvider="EMPTY" defaultSystemProviderType="EMPTY" />',
           '    <Complication type="RANGED_VALUE">',
           '        <Group name="app_awake" %s>' % WIDE,
           '            <Variant mode="AMBIENT" target="alpha" value="0" />']
    out += ["            " + l for l in condition(modes, awake)]
    out += ['        </Group>',
            '        <Group name="app_ambient" %s alpha="0">' % WIDE,
            '            <Variant mode="AMBIENT" target="alpha" value="255" />']
    out += ["            " + l for l in condition(modes, ambient)]
    return out + ['        </Group>', '    </Complication>', '</ComplicationSlot>']


def main():
    xml = open(XML).read()
    head, rest = xml.split(BEGIN)
    tail = rest.split(END)[1]
    body = "\n".join("        " + l for l in slot(xml))
    open(XML, "w").write(head + BEGIN + "\n" + body + "\n        " + END + tail)
    print("app-choice slot written")


if __name__ == "__main__":
    main()
