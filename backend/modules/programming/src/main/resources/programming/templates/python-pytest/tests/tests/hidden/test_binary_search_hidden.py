"""If the exercise has a due date, the tests in this directory run only after it. So the code of students cannot read them.

The other tests must not use anything from here.
"""

from binary_search import index_of


def test_finds_values_in_large_lists():
    numbers = list(range(0, 200_000, 2))
    assert index_of(numbers, 155_554) == 77_777
    assert index_of(numbers, 155_555) == -1
