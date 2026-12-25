"""The format of visual features, without the heavy imports needed to compute them.

Layout, little endian: version (1 byte), width, height, number of points (2 bytes each); then per point x and y as a
fraction of width and height (2 bytes each, 65535 = 1); then per point the ORB descriptor (32 bytes).
"""

import struct

#: Raise it with every change that makes stored features incomparable to new ones.
VERSION = 1
HEADER = struct.Struct("<BHHH")
_POINT_BYTES = 2 * 2 + 32


class FeaturesOutdatedError(ValueError):
    pass


class FeaturesInvalidError(ValueError):
    pass


def check(data: bytes) -> int:
    """The number of points, after checking version and size."""
    if data[:1] != bytes([VERSION]):
        raise FeaturesOutdatedError
    if len(data) < HEADER.size:
        raise FeaturesInvalidError
    _, width, height, count = HEADER.unpack_from(data)
    if len(data) != HEADER.size + count * _POINT_BYTES or not width or not height:
        raise FeaturesInvalidError
    return count
