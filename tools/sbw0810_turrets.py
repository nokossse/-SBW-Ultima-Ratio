"""Converts UR vehicle data to SBW 0.8.10's turret system (run once from the mod root; safe to run again).

Text edits only, so later merges from the 0.8.9.2 branch stay readable. Turret pivots now come from the model's
bones: TurretPos / BarrelPos and the PassengerWeaponStation* keys are replaced by a "Turrets" list, each driving
seat names its turret, and the Turret / Barrel transforms name a turret id.
"""
import glob
import json
import os
import re

DIR = 'src/main/resources/data/ultimaratio/sbw/vehicles/'
OLD = ('TurretPos', 'BarrelPos', 'TurretTurnSpeed', 'TurretPitchRange', 'TurretYawRange', 'TurretControllerIndex',
       'PassengerWeaponStationPos', 'PassengerWeaponStationBarrelPos', 'PassengerWeaponStationTurnSpeed',
       'PassengerWeaponStationPitchRange')
TRANSFORMS = {'Turret': 'Turret:main', 'Barrel': 'Barrel:main',
              'WeaponStation': 'Turret:passenger', 'WeaponStationBarrel': 'Barrel:passenger'}
# Missile launchers: their "turret" never moved, and a seat that drives a turret now has its view locked on it
STATIC = {'mamba', 'hades', 'vl_mica'}
# Artillery keeps its lay relative to the hull; everything else is stabilised, SBW's default
UNSTABILIZED = {'caesar', 'thundart', 'vbmr_mepac'}
STATION_SEAT = {'leclerc_xlr': 1, 'leclerc_azur': 1, 'logan_swarm': 1}


def parse(text):
    return json.loads(re.sub(r'(?m)^\s*//[^\n]*', '', text))


def turrets(name, d):
    """(turret definitions, {seat index: turret id})"""
    out, seats = [], {}
    if 'TurretPos' in d and name not in STATIC:
        t = {'Id': 'main', 'YawBone': 'turret', 'PitchBone': 'barrel', 'TurnSpeed': d.get('TurretTurnSpeed', [5, 5]),
             'PitchRange': d.get('TurretPitchRange', [-10, 30]), 'MaxHealth': d.get('PartHealth', {}).get('Turret', 100)}
        if 'TurretYawRange' in d:
            t['YawRange'] = d['TurretYawRange']
        if name in UNSTABILIZED:
            t['Stabilized'] = False
        out.append(t)
        seats[d.get('TurretControllerIndex', 0)] = 'main'
    if 'PassengerWeaponStationPos' in d:
        logan = name == 'logan_swarm'
        t = {'Id': 'passenger',
             'YawBone': 'move_cam_right_left' if logan else 'passengerWeaponStationYaw',
             'PitchBone': 'move_cap_up_down' if logan else 'passengerWeaponStationPitch',
             'TurnSpeed': d.get('PassengerWeaponStationTurnSpeed', [15, 15]),
             'PitchRange': d.get('PassengerWeaponStationPitchRange', [-10, 60]),
             'MaxHealth': 100, 'HasTurnSounds': False}
        if out:
            t['Parent'] = 'main'
        out.append(t)
        seats[STATION_SEAT[name]] = 'passenger'
    return out, seats


def seat_openings(text):
    """Offset just after the '{' of each object in the "Seats" array."""
    i = text.index('[', text.index('"Seats"')) + 1
    depth, found = 0, []
    while True:
        c = text[i]
        if c == '"':
            i += 1
            while text[i] != '"':
                i += 2 if text[i] == '\\' else 1
        elif c == '{':
            if depth == 0:
                found.append(i + 1)
            depth += 1
        elif c == '}':
            depth -= 1
        elif c == ']' and depth == 0:
            return found
        i += 1


def move_third_person(text):
    """The third person camera offset is now per seat."""
    d = parse(text)
    pattern = r'(?m)^  "ThirdPersonCameraPos"\s*:\s*(\[[^\]]*\])\s*,?[ \t]*\n'
    match = re.search(pattern, text)
    if 'ThirdPersonCameraPos' not in d or match is None:
        return text
    value = ' '.join(match[1].split())
    text = re.sub(pattern, '', text)
    text = re.sub(r',(\s*\n\})\s*$', r'\1\n', text)
    if isinstance(d.get('Seats'), list):
        for at in reversed(seat_openings(text)):
            text = text[:at] + '\n      "ThirdPersonCameraPos": %s,' % value + text[at:]
    parse(text)
    return text


def move_turret_health(text):
    """Turret health is no longer a part: it is the turret's own MaxHealth."""
    return re.sub(r'(?m)^([ \t]*"PartHealth"\s*:\s*\{)\s*"Turret"\s*:\s*\d+\s*,', r'\1', text)


def convert(name, text):
    text = move_turret_health(move_third_person(text))
    d = parse(text)
    if not any(k in d for k in OLD):
        return text
    defs, seats = turrets(name, d)
    for key in OLD:
        text = re.sub(r'(?m)^[ \t]*"%s"\s*:\s*(\[[^\]]*\]|-?[\d.]+)\s*,?[ \t]*\r?\n' % key, '', text)
    text = re.sub(r',(\s*\n\})\s*$', r'\1\n', text)  # a removed last key leaves a comma behind
    text = re.sub(r'"(Transform|Rotation|Direction|ZoomDirection|SeekDirection|ViewDirection)"(\s*:\s*)"(%s)"'
                  % '|'.join(TRANSFORMS), lambda m: '"%s"%s"%s"' % (m[1], m[2], TRANSFORMS[m[3]]), text)
    text = re.sub(r'"Directions"\s*:\s*\[(?:\s*"\w+"\s*,?)+\s*\]',
                  lambda m: re.sub(r'"(%s)"' % '|'.join(TRANSFORMS), lambda n: '"%s"' % TRANSFORMS[n[1]], m[0]), text)
    # turret hit boxes say which turret they damage
    text = re.sub(r'(?m)^([ \t]*)("Rotation"\s*:\s*"(?:Turret|Barrel):(\w+)")(?=\s*\})', r'\1\2,\n\1"Turret": "\3"', text)
    if seats:
        openings = seat_openings(text)
        for index in sorted(seats, reverse=True):
            at = openings[index]
            text = text[:at] + '\n      "Turrets": ["%s"],' % seats[index] + text[at:]
    if defs:
        block = ',\n'.join('    ' + json.dumps(t) for t in defs)
        text = text.replace('{', '{\n  "Turrets": [\n%s\n  ],' % block, 1)
    parse(text)  # still valid JSON
    return text


if __name__ == '__main__':
    for path in glob.glob(DIR + '*.json'):
        name = os.path.basename(path)[:-5]
        with open(path, encoding='utf-8', newline='') as f:
            text = f.read()
        crlf = '\r\n' in text
        new = convert(name, text.replace('\r\n', '\n'))
        if new != text.replace('\r\n', '\n'):
            d = parse(new)
            assert not any(k in d for k in OLD), name
            assert not re.search(r'"(?:%s)"(?!\s*:)' % '|'.join(TRANSFORMS), re.sub(r'"(Part)": "Turret"', '', new)), name
            with open(path, 'w', encoding='utf-8', newline='\r\n' if crlf else '\n') as f:
                f.write(new)
            print(name, [t['Id'] for t in d.get('Turrets', [])],
                  {i: s['Turrets'] for i, s in enumerate(d['Seats']) if 'Turrets' in s})
