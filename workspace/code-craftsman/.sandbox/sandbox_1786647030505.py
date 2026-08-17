## 示例：将升序排序改为倒序排序

# 原始升序（常见错误起点）
numbers = [3, 1, 4, 1, 5, 9, 2, 6]
print("原始列表:", numbers)

# ✅ 改为倒序排序的三种等效方式：
# 方式1：sorted() + reverse=True（返回新列表）
sorted_desc = sorted(numbers, reverse=True)
print("sorted(..., reverse=True):", sorted_desc)

# 方式2：list.sort() + reverse=True（原地排序）
numbers_copy = numbers.copy()
numbers_copy.sort(reverse=True)
print("list.sort(reverse=True):", numbers_copy)

# 方式3：sorted() + reversed()（显式反转）
sorted_reversed = list(reversed(sorted(numbers)))
print("reversed(sorted(...)):", sorted_reversed)

# ✅ 验证：三者结果一致
assert sorted_desc == numbers_copy == sorted_reversed
print("✅ 所有倒序方法结果一致")