"""Add the private image provider and screenshot-folder picker to the base manifest."""
import struct
import sys
from pathlib import Path

from axml_add_queries import build_pool, parse_pool, u16, u32


def patch(src, dest):
    data = Path(src).read_bytes()
    chunks = []
    pos = u16(data, 2)
    while pos < len(data):
        size = u32(data, pos + 4)
        chunks.append(data[pos:pos + size])
        pos += size
    strings, flags, utf8 = parse_pool(chunks[0])
    res_map = next(i for i, ch in enumerate(chunks) if u16(ch, 0) == 0x180)
    resources = list(struct.unpack_from('<' + 'I' * ((len(chunks[res_map]) - 8) // 4), chunks[res_map], 8))
    none = 0xffffffff

    def index(value):
        if value not in strings:
            strings.append(value)
        return strings.index(value)

    def attr(key, resource, value):
        idx = index(key)
        resources.extend([0] * (idx + 1 - len(resources)))
        assert resources[idx] in (0, resource)
        resources[idx] = resource
        ns = index('http://schemas.android.com/apk/res/android')
        if isinstance(value, str):
            raw = typed = index(value)
            kind = 3
        elif isinstance(value, bool):
            raw = none
            kind = 0x12
            typed = none if value else 0
        else:
            raw, kind, typed = none, 0x10, value
        return struct.pack('<IIIHBBI', ns, idx, raw, 8, 0, kind, typed)

    def element(tag, attrs):
        name = index(tag)
        start = struct.pack('<HHIIIIIHHHHHH', 0x102, 16, 36 + 20 * len(attrs),
                            1, none, none, name, 20, 20, len(attrs), 0, 0, 0)
        end = struct.pack('<HHIIIII', 0x103, 16, 24, 1, none, none, name)
        return start + b''.join(attrs) + end

    end_app = next(i for i, ch in enumerate(chunks)
                   if u16(ch, 0) == 0x103 and strings[u32(ch, 20)] == 'application')
    common = lambda name: [attr('name', 0x01010003, 'com.thock.keyboard.' + name),
                           attr('exported', 0x01010010, False)]
    provider = element('provider', common('ClipImages') + [
        attr('authorities', 0x01010018, 'com.thock.keyboard.clipimages'),
        attr('grantUriPermissions', 0x0101001b, True)])
    picker = element('activity', common('ScreenshotFolder'))
    permission_activity = element('activity', common('AutoScreenshots$PermissionActivity'))
    job = element('service', [
        attr('name', 0x01010003, 'com.thock.keyboard.AutoScreenshots'),
        attr('permission', 0x01010006, 'android.permission.BIND_JOB_SERVICE'),
        attr('exported', 0x01010010, True)])
    chunks[end_app:end_app] = [provider, picker, permission_activity, job]
    start_app = next(i for i, ch in enumerate(chunks)
                     if u16(ch, 0) == 0x102 and strings[u32(ch, 20)] == 'application')
    permissions = []
    for permission in ('READ_MEDIA_IMAGES', 'READ_MEDIA_VISUAL_USER_SELECTED', 'READ_EXTERNAL_STORAGE'):
        attrs = [attr('name', 0x01010003, 'android.permission.' + permission)]
        if permission == 'READ_EXTERNAL_STORAGE':
            attrs.append(attr('maxSdkVersion', 0x01010271, 32))
        permissions.append(element('uses-permission', attrs))
    chunks[start_app:start_app] = permissions
    chunks[0] = build_pool(strings, flags & ~1, utf8)
    chunks[res_map] = struct.pack('<HHI', 0x180, 8, 8 + 4 * len(resources)) + struct.pack('<' + 'I' * len(resources), *resources)
    body = b''.join(chunks)
    Path(dest).write_bytes(struct.pack('<HHI', 3, 8, 8 + len(body)) + body)


if __name__ == '__main__':
    patch(*sys.argv[1:])
