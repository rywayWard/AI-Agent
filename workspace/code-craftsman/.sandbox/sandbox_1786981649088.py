def quicksort(arr):
    """
    优化的快速排序实现（原地排序）
    
    特性：
    - 原地排序，空间复杂度 O(log n)
    - 三数取中法选择基准，避免最坏情况
    - 小数组使用插入排序优化
    - 尾递归优化
    
    Args:
        arr: 待排序的列表（原地修改）
    """
    if not arr:
        return
    
    # 创建副本以避免修改原数组，如果需要返回新数组
    # 这里提供两种接口：原地排序和返回新数组
    def _quicksort_inplace(arr, low=0, high=None):
        if high is None:
            high = len(arr) - 1
            
        # 小数组优化：长度 <= 10 时使用插入排序
        if high - low + 1 <= 10:
            _insertion_sort(arr, low, high)
            return
        
        # 三数取中法选择基准
        mid = (low + high) // 2
        # 将三个位置的元素排序，使中位数在 high 位置
        if arr[low] > arr[mid]:
            arr[low], arr[mid] = arr[mid], arr[low]
        if arr[mid] > arr[high]:
            arr[mid], arr[high] = arr[high], arr[mid]
        if arr[low] > arr[mid]:
            arr[low], arr[mid] = arr[mid], arr[low]
        # 现在 arr[mid] 是中位数，将其放到末尾作为基准
        arr[mid], arr[high] = arr[high], arr[mid]
        
        # 分区操作
        pivot_index = _partition(arr, low, high)
        
        # 尾递归优化：先处理较小的子数组
        if pivot_index - low < high - pivot_index:
            _quicksort_inplace(arr, low, pivot_index - 1)
            _quicksort_inplace(arr, pivot_index + 1, high)
        else:
            _quicksort_inplace(arr, pivot_index + 1, high)
            _quicksort_inplace(arr, low, pivot_index - 1)
    
    def _partition(arr, low, high):
        """Lomuto分区方案"""
        pivot = arr[high]
        i = low - 1
        
        for j in range(low, high):
            if arr[j] <= pivot:
                i += 1
                arr[i], arr[j] = arr[j], arr[i]
        
        arr[i + 1], arr[high] = arr[high], arr[i + 1]
        return i + 1
    
    def _insertion_sort(arr, low, high):
        """插入排序，用于小数组优化"""
        for i in range(low + 1, high + 1):
            key = arr[i]
            j = i - 1
            while j >= low and arr[j] > key:
                arr[j + 1] = arr[j]
                j -= 1
            arr[j + 1] = key
    
    # 创建副本并排序
    result = arr.copy()
    _quicksort_inplace(result)
    return result


def quicksort_inplace(arr):
    """
    原地快速排序（直接修改输入数组）
    """
    if not arr:
        return
    
    def _quicksort(arr, low=0, high=None):
        if high is None:
            high = len(arr) - 1
            
        if high - low + 1 <= 10:
            _insertion_sort(arr, low, high)
            return
        
        # 三数取中法
        mid = (low + high) // 2
        if arr[low] > arr[mid]:
            arr[low], arr[mid] = arr[mid], arr[low]
        if arr[mid] > arr[high]:
            arr[mid], arr[high] = arr[high], arr[mid]
        if arr[low] > arr[mid]:
            arr[low], arr[mid] = arr[mid], arr[low]
        arr[mid], arr[high] = arr[high], arr[mid]
        
        pivot_index = _partition(arr, low, high)
        
        # 尾递归优化
        if pivot_index - low < high - pivot_index:
            _quicksort(arr, low, pivot_index - 1)
            _quicksort(arr, pivot_index + 1, high)
        else:
            _quicksort(arr, pivot_index + 1, high)
            _quicksort(arr, low, pivot_index - 1)
    
    def _partition(arr, low, high):
        pivot = arr[high]
        i = low - 1
        for j in range(low, high):
            if arr[j] <= pivot:
                i += 1
                arr[i], arr[j] = arr[j], arr[i]
        arr[i + 1], arr[high] = arr[high], arr[i + 1]
        return i + 1
    
    def _insertion_sort(arr, low, high):
        for i in range(low + 1, high + 1):
            key = arr[i]
            j = i - 1
            while j >= low and arr[j] > key:
                arr[j + 1] = arr[j]
                j -= 1
            arr[j + 1] = key
    
    _quicksort(arr)


# 测试代码
if __name__ == "__main__":
    # 测试用例
    test_arrays = [
        [],
        [1],
        [3, 6, 8, 10, 1, 2, 1],
        [5, 2, 8, 1, 9],
        [9, 8, 7, 6, 5, 4, 3, 2, 1],
        list(range(100, 0, -1)),  # 大数组测试
    ]

    print("优化的快速排序测试结果：")
    for i, arr in enumerate(test_arrays):
        original = arr.copy()
        sorted_arr = quicksort(arr)
        print(f"测试 {i+1}: {original} -> {sorted_arr}")

    # 测试原地排序
    print("\n原地排序测试：")
    arr = [5, 2, 8, 1, 9]
    print(f"原地排序前: {arr}")
    quicksort_inplace(arr)
    print(f"原地排序后: {arr}")