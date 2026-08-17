def bubble_sort(arr):
    result = arr.copy()
    n = len(result)
    
    for i in range(n):
        swapped = False
        
        for j in range(0, n - i - 1):
            if result[j] > result[j + 1]:
                result[j], result[j + 1] = result[j + 1], result[j]
                swapped = True
        
        if not swapped:
            break
    
    return result


def bubble_sort_inplace(arr):
    n = len(arr)
    
    for i in range(n):
        swapped = False
        for j in range(0, n - i - 1):
            if arr[j] > arr[j + 1]:
                arr[j], arr[j + 1] = arr[j + 1], arr[j]
                swapped = True
        if not swapped:
            break

# 测试代码
test_cases = [
    [64, 34, 25, 12, 22, 11, 90],
    [5, 2, 8, 1, 9],
    [1],
    [],
    [3, 3, 3, 3],
    [5, 4, 3, 2, 1]
]

print("冒泡排序测试结果：")
for i, test_arr in enumerate(test_cases):
    original = test_arr.copy()
    sorted_arr = bubble_sort(test_arr)
    print(f"测试 {i+1}: {original} -> {sorted_arr}")

print("\n原地排序测试：")
arr = [64, 34, 25, 12, 22, 11, 90]
print(f"排序前: {arr}")
bubble_sort_inplace(arr)
print(f"排序后: {arr}")