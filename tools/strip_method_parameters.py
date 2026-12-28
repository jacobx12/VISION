#!/usr/bin/env python3
"""Remove MethodParameters class-file attributes for D8 34 compatibility."""
import argparse
import struct
from pathlib import Path


def u2(data, pos): return struct.unpack_from('>H', data, pos)[0]
def u4(data, pos): return struct.unpack_from('>I', data, pos)[0]


def strip_class(data: bytes) -> bytes:
    if len(data) < 10 or data[:4] != b'\xca\xfe\xba\xbe':
        raise ValueError('not a Java class file')
    cp_count = u2(data, 8)
    pos = 10
    cp_utf8 = {}
    index = 1
    while index < cp_count:
        tag = data[pos]
        start = pos
        pos += 1
        if tag == 1:
            length = u2(data, pos); pos += 2
            raw = data[pos:pos+length]
            try: cp_utf8[index] = raw.decode('utf-8', 'replace')
            except Exception: cp_utf8[index] = ''
            pos += length
        elif tag in (3, 4): pos += 4
        elif tag in (5, 6): pos += 8; index += 1
        elif tag in (7, 8, 16, 19, 20): pos += 2
        elif tag in (9, 10, 11, 12, 17, 18): pos += 4
        elif tag == 15: pos += 3
        else: raise ValueError('unknown constant pool tag %s at %s' % (tag, start))
        index += 1
    if pos + 8 > len(data): raise ValueError('truncated class header')
    pos += 6  # access_flags, this_class, super_class
    interfaces_count = u2(data, pos); pos += 2 + interfaces_count * 2
    # Preserve the complete header and interfaces before rewriting members.
    prefix = bytearray(data[:pos])

    def copy_members(buf, cursor):
        count = u2(buf, cursor); cursor += 2
        out = bytearray(struct.pack('>H', count))
        removed = 0
        for _ in range(count):
            if cursor + 8 > len(buf): raise ValueError('truncated member')
            head = buf[cursor:cursor+6]; cursor += 6
            attr_count = u2(buf, cursor); cursor += 2
            attrs = bytearray(); kept = 0
            for _a in range(attr_count):
                name_index = u2(buf, cursor); length = u4(buf, cursor+2)
                end = cursor + 6 + length
                if end > len(buf): raise ValueError('truncated member attribute')
                name = cp_utf8.get(name_index, '')
                if name == 'MethodParameters':
                    removed += 1
                else:
                    attrs.extend(buf[cursor:end]); kept += 1
                cursor = end
            out.extend(head); out.extend(struct.pack('>H', kept)); out.extend(attrs)
        return out, cursor, removed

    fields, pos, _ = copy_members(data, pos)
    methods, pos, removed_methods = copy_members(data, pos)
    if pos + 2 > len(data): raise ValueError('truncated class attributes')
    class_attr_count = u2(data, pos)
    class_tail = data[pos:]
    result = prefix + fields + methods + class_tail
    if removed_methods:
        return bytes(result)
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('classes_dir', type=Path)
    args = parser.parse_args()
    files = list(args.classes_dir.rglob('*.class'))
    changed = 0
    for path in files:
        original = path.read_bytes()
        updated = strip_class(original)
        if updated != original:
            path.write_bytes(updated); changed += 1
    print('MethodParameters stripped from %d of %d class files.' % (changed, len(files)))

if __name__ == '__main__': main()
