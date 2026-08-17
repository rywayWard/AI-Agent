import unittest
from quicksort import quicksort


class TestQuicksort(unittest.TestCase):
    def test_empty_list(self):
        self.assertEqual(quicksort([]), [])

    def test_single_element(self):
        self.assertEqual(quicksort([42]), [42])

    def test_sorted_list(self):
        self.assertEqual(quicksort([1, 2, 3, 4]), [1, 2, 3, 4])

    def test_reverse_sorted_list(self):
        self.assertEqual(quicksort([4, 3, 2, 1]), [1, 2, 3, 4])

    def test_with_duplicates(self):
        self.assertEqual(quicksort([3, 1, 4, 1, 5, 9, 2, 6, 5]), [1, 1, 2, 3, 4, 5, 5, 6, 9])

    def test_negative_numbers(self):
        self.assertEqual(quicksort([-3, -1, -4, 0, 2]), [-4, -3, -1, 0, 2])


if __name__ == "__main__":
    unittest.main()
