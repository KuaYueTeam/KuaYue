#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
KuayueFix - 跨越(KuaYue) 存档修复工具

症状: 崩溃日志出现
    java.lang.NullPointerException ... TrainCouplerTickEvents.serverTick(TrainCouplerTickEvents.java:53)
原因: 存档 data/train_extension_store.dat 里残留了"已不存在的列车"的连挂记录,
      且记录带 shouldRemap=1。mod 每 40 tick 取一次 train 表(未判空) → 空指针 → 读档必崩。

用法:
    KuayueFix              # 交互菜单
    KuayueFix --scan       # 只体检, 不改任何文件
    KuayueFix --fix        # 体检并修复(自动备份)
    KuayueFix --minecraft "D:\\.minecraft" --fix

发布包内提供 KuayueFix.exe(免 Python) 与 KuayueFix.bat(Python 版入口)。
只依赖 Python 标准库。
"""

import argparse
import gzip
import os
import shutil
import struct
import sys
import time

VERSION = '1.0'

# ---------------------------------------------------------------- NBT 读写
# 节点表示: (tag_type, value)；compound 的 value 是 {名称: 节点}；list 的 value 是 (元素类型, [元素值])


class _Reader:
    def __init__(self, buf):
        self.b = buf
        self.i = 0

    def u1(self):
        v = self.b[self.i]
        self.i += 1
        return v

    def take(self, n):
        v = self.b[self.i:self.i + n]
        self.i += n
        return v

    def i2(self):
        v = struct.unpack_from('>h', self.b, self.i)[0]
        self.i += 2
        return v

    def u2(self):
        v = struct.unpack_from('>H', self.b, self.i)[0]
        self.i += 2
        return v

    def i4(self):
        v = struct.unpack_from('>i', self.b, self.i)[0]
        self.i += 4
        return v

    def i8(self):
        v = struct.unpack_from('>q', self.b, self.i)[0]
        self.i += 8
        return v

    def f4(self):
        v = struct.unpack_from('>f', self.b, self.i)[0]
        self.i += 4
        return v

    def f8(self):
        v = struct.unpack_from('>d', self.b, self.i)[0]
        self.i += 8
        return v

    def s(self):
        n = self.u2()
        return self.take(n).decode('utf-8', 'surrogateescape')


def _read_payload(r, t):
    if t == 1:
        return struct.unpack('>b', r.take(1))[0]
    if t == 2:
        return r.i2()
    if t == 3:
        return r.i4()
    if t == 4:
        return r.i8()
    if t == 5:
        return r.f4()
    if t == 6:
        return r.f8()
    if t == 7:
        return r.take(r.i4())
    if t == 8:
        return r.s()
    if t == 9:
        et = r.u1()
        n = r.i4()
        return (et, [_read_payload(r, et) for _ in range(n)])
    if t == 10:
        d = {}
        while True:
            tt = r.u1()
            if tt == 0:
                break
            name = r.s()
            d[name] = (tt, _read_payload(r, tt))
        return d
    if t == 11:
        n = r.i4()
        return [r.i4() for _ in range(n)]
    if t == 12:
        n = r.i4()
        return [r.i8() for _ in range(n)]
    raise ValueError('未知 NBT 类型 %d' % t)


def _write_payload(out, t, v):
    if t == 1:
        out += struct.pack('>b', v)
    elif t == 2:
        out += struct.pack('>h', v)
    elif t == 3:
        out += struct.pack('>i', v)
    elif t == 4:
        out += struct.pack('>q', v)
    elif t == 5:
        out += struct.pack('>f', v)
    elif t == 6:
        out += struct.pack('>d', v)
    elif t == 7:
        out += struct.pack('>i', len(v))
        out += v
    elif t == 8:
        b = v.encode('utf-8', 'surrogateescape')
        out += struct.pack('>H', len(b))
        out += b
    elif t == 9:
        et, items = v
        out += struct.pack('>Bi', et, len(items))
        for it in items:
            _write_payload(out, et, it)
    elif t == 10:
        for name, (tt, val) in v.items():
            out += struct.pack('>B', tt)
            b = name.encode('utf-8', 'surrogateescape')
            out += struct.pack('>H', len(b))
            out += b
            _write_payload(out, tt, val)
        out += b'\x00'
    elif t == 11:
        out += struct.pack('>i', len(v))
        for x in v:
            out += struct.pack('>i', x)
    elif t == 12:
        out += struct.pack('>i', len(v))
        for x in v:
            out += struct.pack('>q', x)
    else:
        raise ValueError('未知 NBT 类型 %d' % t)


def nbt_read(path):
    raw = open(path, 'rb').read()
    if raw[:2] == b'\x1f\x8b':
        raw = gzip.decompress(raw)
    r = _Reader(raw)
    t = r.u1()
    name = r.s()
    return (t, name, _read_payload(r, t))


def nbt_write(path, root):
    t, name, val = root
    out = bytearray()
    out += struct.pack('>B', t)
    nb = name.encode('utf-8', 'surrogateescape')
    out += struct.pack('>H', len(nb))
    out += nb
    _write_payload(out, t, val)
    tmp = path + '.tmp'
    with open(tmp, 'wb') as f:
        f.write(gzip.compress(bytes(out), compresslevel=6))
    os.replace(tmp, path)


# ---------------------------------------------------------------- 工具函数

def uuid_bytes(nbt_int_array):
    return struct.pack('>IIII', *[v & 0xFFFFFFFF for v in nbt_int_array])


def uuid_str(nbt_int_array):
    h = uuid_bytes(nbt_int_array).hex()
    return '%s-%s-%s-%s-%s' % (h[0:8], h[8:12], h[12:16], h[16:20], h[20:])


def find_mc_dirs(explicit=None):
    cands = []
    if explicit:
        cands.append(explicit)
    env = os.environ.get('APPDATA')
    if env:
        cands.append(os.path.join(env, '.minecraft'))
    if getattr(sys, 'frozen', False):
        here = os.path.dirname(os.path.abspath(sys.executable))
    else:
        here = os.path.dirname(os.path.abspath(__file__))
    cfg = os.path.join(here, '.last_minecraft')
    if os.path.exists(cfg):
        cands.append(open(cfg, encoding='utf-8').read().strip())
    for drive in 'CDEFGH':
        cands.append('%s:\\.minecraft' % drive)
    seen, out = set(), []
    for c in cands:
        if not c or not os.path.isdir(c):
            continue
        key = os.path.normcase(os.path.abspath(c))
        if key in seen:
            continue
        seen.add(key)
        out.append(os.path.abspath(c))
    return out


def find_saves(mc_dir):
    """返回 [(存档路径, 存档名), ...]"""
    saves = []
    versions = os.path.join(mc_dir, 'versions')
    if os.path.isdir(versions):
        for ver in sorted(os.listdir(versions)):
            sv = os.path.join(versions, ver, 'saves')
            if os.path.isdir(sv):
                for name in sorted(os.listdir(sv)):
                    p = os.path.join(sv, name)
                    if os.path.isfile(os.path.join(p, 'level.dat')):
                        saves.append((p, name))
    plain = os.path.join(mc_dir, 'saves')
    if os.path.isdir(plain):
        for name in sorted(os.listdir(plain)):
            p = os.path.join(plain, name)
            if os.path.isfile(os.path.join(p, 'level.dat')):
                saves.append((p, name))
    return saves


def load_live_trains(save_dir):
    """读取 create_tracks.dat → {uuid_bytes: 车厢数}；读不到返回 None"""
    p = os.path.join(save_dir, 'data', 'create_tracks.dat')
    if not os.path.isfile(p):
        return None
    try:
        root = nbt_read(p)
        trains = root[2]['data'][1]['Trains'][1][1]
    except Exception:
        return None
    live = {}
    for t in trains:
        try:
            live[uuid_bytes(t['Id'][1])] = len(t['Carriages'][1][1])
        except Exception:
            continue
    return live


def analyse(save_dir):
    """返回 (状态, 详情)。状态: nofile / ok / broken / unknown"""
    store = os.path.join(save_dir, 'data', 'train_extension_store.dat')
    if not os.path.isfile(store):
        return 'nofile', []
    root = nbt_read(store)
    try:
        data = root[2]['data'][1]
    except Exception:
        return 'unknown', []
    live = load_live_trains(save_dir)
    if live is None:
        return 'unknown', []

    issues = []
    for key, (tt, entry) in data.items():
        if not key.startswith('data'):
            continue
        tid = uuid_bytes(entry['trainId'][1])
        carriages = {k: v for k, v in entry.items() if k.startswith('conductor')}
        if tid not in live:
            flagged = [k for k, v in carriages.items() if v[1].get('shouldRemap', (0, 0))[1]]
            issues.append({
                'kind': 'orphan', 'key': key, 'train': uuid_str(entry['trainId'][1]),
                'carriages': len(carriages), 'flagged': flagged,
            })
        else:
            n = live[tid]
            over = [k for k, v in carriages.items()
                    if v[1].get('shouldRemap', (0, 0))[1] and int(k[9:]) >= n]
            if over:
                issues.append({
                    'kind': 'outofrange', 'key': key, 'train': uuid_str(entry['trainId'][1]),
                    'carriages': len(carriages), 'flagged': over, 'live': n,
                })
    return ('broken' if issues else 'ok'), issues


def fix(save_dir, mc_dir, verbose=True):
    store = os.path.join(save_dir, 'data', 'train_extension_store.dat')
    root = nbt_read(store)
    data = root[2]['data'][1]
    live = load_live_trains(save_dir)

    # 备份
    save_name = os.path.basename(save_dir.rstrip('\\/'))
    stamp = time.strftime('%Y%m%d-%H%M%S')
    bdir = os.path.join(mc_dir, 'KuayueFix_backups',
                        '%s_%s' % (save_name, stamp))
    os.makedirs(bdir, exist_ok=True)
    shutil.copy2(store, os.path.join(bdir, 'train_extension_store.dat'))
    for extra in ('create_tracks.dat',):
        src = os.path.join(save_dir, 'data', extra)
        if os.path.isfile(src):
            shutil.copy2(src, os.path.join(bdir, extra))

    dropped, fixed_idx = [], []
    kept = {}
    for key, (tt, entry) in data.items():
        if not key.startswith('data'):
            continue
        tid = uuid_bytes(entry['trainId'][1])
        if tid not in live:
            dropped.append(key)
            continue
        n = live[tid]
        for k, v in list(entry.items()):
            if not k.startswith('conductor'):
                continue
            if v[1].get('shouldRemap', (0, 0))[1] and int(k[9:]) >= n:
                v[1]['shouldRemap'] = (1, 0)   # 越界项不再重映射, 避免取车厢时越界/空指针
                fixed_idx.append('%s.%s' % (key, k))
        kept[key] = (tt, entry)

    # 重新编号, 保证 data0..dataN 连续(mod 是顺序读到断号为止)
    new_data = {}
    for i, (k, v) in enumerate([(k, v) for k, v in kept.items()]):
        new_data['data%d' % i] = v
    # 冷却表只保留两端列车都还存在的记录
    if 'cooldowns' in data:
        et, (elem_type, items) = data['cooldowns']
        alive = []
        for cd in items:
            try:
                ta = uuid_bytes(cd['locA'][1]['trainId'][1])
                tb = uuid_bytes(cd['locB'][1]['trainId'][1])
            except Exception:
                continue
            if ta in live and tb in live:
                alive.append(cd)
        new_data['cooldowns'] = (et, (elem_type, alive))
    root[2]['data'] = (10, new_data)

    nbt_write(store, root)

    # 回读校验：能解析、条目数与写入一致
    chk = nbt_read(store)
    expect = len([k for k in new_data if k.startswith('data')])
    got = len([k for k in chk[2]['data'][1] if k.startswith('data')])
    ok = (got == expect)

    if verbose:
        print('    删除孤立记录: %d 条 %s' % (len(dropped), ('(' + ', '.join(dropped) + ')') if dropped else ''))
        if fixed_idx:
            print('    修正越界重映射标记: %d 处' % len(fixed_idx))
        print('    备份: %s' % bdir)
        print('    校验: %s' % ('通过' if ok else '失败，请用备份还原'))
    return ok, bdir


# ---------------------------------------------------------------- 报告 / 菜单

def scan_all(mc_dirs, verbose=True):
    total, bad = 0, []
    for mc in mc_dirs:
        saves = find_saves(mc)
        if verbose:
            print('\n[Minecraft] %s   （%d 个存档）' % (mc, len(saves)))
        for path, name in saves:
            total += 1
            try:
                state, issues = analyse(path)
            except Exception as e:
                print('  ?  %-22s 读取失败: %s' % (name, e))
                continue
            if state == 'nofile':
                if verbose:
                    print('  -  %-22s 无跨越连挂数据' % name)
            elif state == 'unknown':
                print('  ?  %-22s 无法判断（缺少列车数据）' % name)
            elif state == 'ok':
                if verbose:
                    print('  √  %-22s 正常' % name)
            else:
                bad.append((mc, path, name))
                print('  ×  %-22s 发现 %d 条问题记录 —— 读档会崩' % (name, len(issues)))
                for it in issues:
                    if it['kind'] == 'orphan':
                        print('       · %s  列车 %s 已不存在，残留 %d 节车厢记录%s'
                              % (it['key'], it['train'][:8], it['carriages'],
                                 ('，其中 %d 处标记待重映射' % len(it['flagged'])) if it['flagged'] else ''))
                    else:
                        print('       · %s  列车 %s 只有 %d 节车厢，但记录里有 %d 节（越界 %d 处会崩）'
                              % (it['key'], it['train'][:8], it['live'], it['carriages'], len(it['flagged'])))
    return total, bad


def menu():
    print('=' * 62)
    print(' KuayueFix  v%s   —— 跨越(KuaYue) 存档修复工具' % VERSION)
    print(' 修复原版崩溃: TrainCouplerTickEvents.java:53')
    print('=' * 62)
    mc_dirs = find_mc_dirs()
    if not mc_dirs:
        print('没找到 .minecraft 目录，请用 --minecraft "路径" 指定。')
        return 1
    print('检测到 %d 个 Minecraft 目录:' % len(mc_dirs))
    for i, d in enumerate(mc_dirs):
        print('  [%d] %s' % (i + 1, d))
    pick = input('\n用哪个编号? (直接回车=1) ').strip() or '1'
    try:
        mc = mc_dirs[int(pick) - 1]
    except Exception:
        print('编号无效')
        return 1
    if getattr(sys, 'frozen', False):
        here = os.path.dirname(os.path.abspath(sys.executable))
    else:
        here = os.path.dirname(os.path.abspath(__file__))
    with open(os.path.join(here, '.last_minecraft'), 'w', encoding='utf-8') as f:
        f.write(mc)

    print('\n>>> 1 = 只体检    2 = 体检并修复')
    mode = input('选择 (回车=1) ').strip() or '1'

    _, bad = scan_all([mc])
    if mode != '2':
        if bad:
            print('\n共 %d 个存档有问题。再次运行选 2 即可修复（会先自动备份）。' % len(bad))
        return 0
    if not bad:
        print('\n没有需要修复的存档。')
        return 0

    for mcd, path, name in bad:
        print('\n>>> 正在修复: %s' % name)
        try:
            ok, bdir = fix(path, mcd)
        except Exception as e:
            print('    失败: %s' % e)
    print('\n修复完成。若游戏正在运行，请先退出再修复，否则会被内存中的旧数据覆盖。')
    return 0


def main():
    ap = argparse.ArgumentParser(description='KuayueFix - 跨越(KuaYue) 存档修复工具')
    ap.add_argument('--minecraft', help='.minecraft 目录')
    ap.add_argument('--scan', action='store_true', help='只体检')
    ap.add_argument('--fix', action='store_true', help='体检并修复')
    ap.add_argument('--menu', action='store_true', help='交互菜单')
    ap.add_argument('--version', action='version', version='KuayueFix v%s' % VERSION)
    args = ap.parse_args()

    if args.menu or (not args.scan and not args.fix):
        return menu()

    mc_dirs = find_mc_dirs(args.minecraft)
    if not mc_dirs:
        print('没找到 .minecraft 目录，请用 --minecraft "路径" 指定。')
        return 1
    total, bad = scan_all(mc_dirs)
    print('\n共 %d 个存档，%d 个有问题。' % (total, len(bad)))
    if args.fix and bad:
        for mcd, path, name in bad:
            print('\n>>> 修复: %s' % name)
            try:
                fix(path, mcd)
            except Exception as e:
                print('    失败: %s' % e)
    return 0


if __name__ == '__main__':
    sys.exit(main())
