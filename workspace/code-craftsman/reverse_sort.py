# Python 倒序排序示例
# 支持 sorted()（返回新列表）和 list.sort()（原地排序）

# 示例数据
numbers = [3, 1, 4, 1, 5, 9, 2, 6]
print("原始列表:", numbers)

# 方法1：sorted() 返回新列表（倒序）
sorted_desc = sorted(numbers, reverse=True)
print("sorted(numbers, reverse=True):", sorted_desc)

# 方法2：list.sort() 原地倒序
numbers_copy = numbers.copy()
numbers_copy.sort(reverse=True)
print("numbers_copy.sort(reverse=True):", numbers_copy)

# 验证两者结果一致
assert sorted_desc == numbers_copy, "两种方法结果不一致！"
print("[OK] 倒序排序验证通过")