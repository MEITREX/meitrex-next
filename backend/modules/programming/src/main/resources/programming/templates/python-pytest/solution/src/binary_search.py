def index_of(numbers: list[int], value: int) -> int:
    """Return the index of value in the ascending list numbers, or -1 if it is not there."""
    low, high = 0, len(numbers) - 1
    while low <= high:
        middle = (low + high) // 2
        if numbers[middle] < value:
            low = middle + 1
        elif numbers[middle] > value:
            high = middle - 1
        else:
            return middle
    return -1
