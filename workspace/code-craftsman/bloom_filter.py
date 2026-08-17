import math
import hashlib
from typing import Any, List


class BloomFilter:
    """
    布隆过滤器实现
    
    布隆过滤器是一种概率型数据结构，用于快速判断一个元素是否可能存在于集合中。
    特点：
    - 可能产生假阳性（false positive），但不会产生假阴性（false negative）
    - 空间效率高，适合大数据量场景
    - 不支持删除操作（标准实现）
    """
    
    def __init__(self, capacity: int, error_rate: float = 0.01):
        """
        初始化布隆过滤器
        
        Args:
            capacity: 预期存储的元素数量
            error_rate: 期望的错误率（假阳性率）
        """
        if capacity <= 0:
            raise ValueError("Capacity must be positive")
        if not (0 < error_rate < 1):
            raise ValueError("Error rate must be between 0 and 1")
        
        # 计算最优的位数组大小m和哈希函数数量k
        # m = -(n * ln(p)) / (ln(2)^2)
        # k = (m/n) * ln(2)
        self.capacity = capacity
        self.error_rate = error_rate
        
        # 计算位数组大小m
        self.bit_array_size = int(-capacity * math.log(error_rate) / (math.log(2) ** 2))
        
        # 计算哈希函数数量k
        self.hash_count = max(1, int((self.bit_array_size / capacity) * math.log(2)))
        
        # 初始化位数组（使用bytearray更节省内存）
        self.bit_array = bytearray((self.bit_array_size + 7) // 8)
        
        # 用于生成不同种子的哈希函数
        self._hash_seeds = [i for i in range(self.hash_count)]
    
    def _get_bit_position(self, item: Any, seed: int) -> int:
        """
        获取元素在位数组中的位置
        使用SHA256哈希，通过不同种子生成多个独立哈希值
        """
        # 将item转换为bytes
        if isinstance(item, str):
            item_bytes = item.encode('utf-8')
        elif isinstance(item, bytes):
            item_bytes = item
        else:
            item_bytes = str(item).encode('utf-8')
        
        # 使用SHA256哈希，添加seed来生成不同的哈希值
        hash_input = item_bytes + str(seed).encode('utf-8')
        hash_obj = hashlib.sha256(hash_input)
        hash_value = int(hash_obj.hexdigest()[:16], 16)  # 取前16位十六进制数
        
        # 确保位置在有效范围内
        return abs(hash_value) % self.bit_array_size
    
    def _set_bit(self, position: int):
        """设置指定位为1"""
        byte_index = position // 8
        bit_index = position % 8
        self.bit_array[byte_index] |= (1 << bit_index)
    
    def _get_bit(self, position: int) -> bool:
        """获取指定位的值"""
        byte_index = position // 8
        bit_index = position % 8
        return bool(self.bit_array[byte_index] & (1 << bit_index))
    
    def add(self, item: Any):
        """
        向布隆过滤器中添加元素
        
        Args:
            item: 要添加的元素
        """
        for i in range(self.hash_count):
            position = self._get_bit_position(item, self._hash_seeds[i])
            self._set_bit(position)
    
    def contains(self, item: Any) -> bool:
        """
        检查元素是否可能存在于布隆过滤器中
        
        Args:
            item: 要查询的元素
            
        Returns:
            bool: True表示元素可能存在（可能有假阳性），False表示元素一定不存在
        """
        for i in range(self.hash_count):
            position = self._get_bit_position(item, self._hash_seeds[i])
            if not self._get_bit(position):
                return False
        return True
    
    def size(self) -> int:
        """返回位数组的实际大小（位数）"""
        return self.bit_array_size
    
    def get_hash_count(self) -> int:
        """返回哈希函数数量"""
        return self.hash_count
    
    def estimated_error_rate(self) -> float:
        """返回理论上的错误率"""
        return (1 - math.exp(-self.hash_count * self.capacity / self.bit_array_size)) ** self.hash_count
    
    
# 使用示例和测试
if __name__ == "__main__":
    # 创建布隆过滤器，预期存储1000个元素，错误率1%
    bf = BloomFilter(capacity=1000, error_rate=0.01)
    
    # 添加一些元素
    test_items = ["apple", "banana", "cherry", "date", "elderberry"]
    for item in test_items:
        bf.add(item)
    
    # 测试存在的元素
    print("Testing existing items:")
    for item in test_items:
        result = bf.contains(item)
        print(f"'{item}' -> {result}")
    
    # 测试不存在的元素
    print("\nTesting non-existing items:")
    non_existing = ["grape", "kiwi", "lemon", "mango"]
    for item in non_existing:
        result = bf.contains(item)
        print(f"'{item}' -> {result}")
    
    print(f"\nBloom Filter Stats:")
    print(f"Bit array size: {bf.size()} bits")
    print(f"Hash functions count: {bf.get_hash_count()}" )
    print(f"Estimated error rate: {bf.estimated_error_rate():.4f}")
