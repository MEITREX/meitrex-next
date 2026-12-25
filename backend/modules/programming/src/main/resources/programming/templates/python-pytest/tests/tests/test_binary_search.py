from binary_search import index_of

NUMBERS = [1, 3, 5, 7, 9, 11]


def test_finds_values():
    assert [index_of(NUMBERS, n) for n in NUMBERS] == list(range(len(NUMBERS)))


def test_reports_missing_values():
    assert index_of(NUMBERS, 4) == -1
    assert index_of(NUMBERS, 12) == -1


def test_accepts_empty_list():
    assert index_of([], 1) == -1
