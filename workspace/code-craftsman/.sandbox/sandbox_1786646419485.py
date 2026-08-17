def demonstrate_ascending_sort():
    # 示例1：整数列表升序排序
    numbers = [64, 34, 25, 12, 22, 11, 90]
    sorted_numbers = sorted(numbers)
    print("原始数字列表:", numbers)
    print("升序排序后:", sorted_numbers)
    
    # 示例2：字符串列表升序排序（字典序）
    words = ["banana", "apple", "cherry", "date"]
    sorted_words = sorted(words)
    print("\n原始字符串列表:", words)
    print("升序排序后:", sorted_words)

if __name__ == "__main__":
    demonstrate_ascending_sort()