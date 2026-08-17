# Example: Convert ascending sort to descending sort

# Original ascending list
numbers = [3, 1, 4, 1, 5, 9, 2, 6]
print("Original list:", numbers)

# ✅ Three equivalent ways to sort in descending order:
# Method 1: sorted() with reverse=True (returns new list)
sorted_desc = sorted(numbers, reverse=True)
print("sorted(..., reverse=True):", sorted_desc)

# Method 2: list.sort() with reverse=True (in-place)
numbers_copy = numbers.copy()
numbers_copy.sort(reverse=True)
print("list.sort(reverse=True):", numbers_copy)

# Method 3: reversed(sorted(...)) (explicit reversal)
sorted_reversed = list(reversed(sorted(numbers)))
print("reversed(sorted(...)):", sorted_reversed)

# Verify all methods produce identical result
assert sorted_desc == numbers_copy == sorted_reversed
print("[OK] All descending sort methods yield identical result")