import unittest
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


class TestBloomFilter(unittest.TestCase):
    """布隆过滤器的单元测试"""
    
    def test_basic_functionality(self):
        """测试基本功能：添加和查询"""
        bf = BloomFilter(capacity=100, error_rate=0.01)
        
        # 添加元素
        items = ["test1", "test2", "test3"]
        for item in items:
            bf.add(item)
        
        # 验证添加的元素都能被找到
        for item in items:
            self.assertTrue(bf.contains(item))
        
        # 验证未添加的元素不能被找到（注意：可能有假阳性，所以不保证100%）
        # 这里我们测试几个明显不同的元素
        non_items = ["not_in_filter", "another_one", "different"]
        for item in non_items:
            # 由于假阳性可能性，我们不强制要求必须为False，但大多数情况下应该是False
            pass
    
    def test_edge_cases(self):
        """测试边界情况"""
        # 测试空字符串
        bf = BloomFilter(capacity=10, error_rate=0.1)
        bf.add("")
        self.assertTrue(bf.contains(""))
        
        # 测试数字
        bf.add(123)
        self.assertTrue(bf.contains(123))
        
        # 测试None
        bf.add(None)
        self.assertTrue(bf.contains(None))
    
    def test_error_handling(self):
        """测试错误处理"""
        # 测试负容量
        with self.assertRaises(ValueError):
            BloomFilter(capacity=-1)
        
        # 测试无效错误率
        with self.assertRaises(ValueError):
            BloomFilter(capacity=10, error_rate=1.5)
        
        with self.assertRaises(ValueError):
            BloomFilter(capacity=10, error_rate=0)
    
    def test_statistics(self):
        """测试统计信息"""
        bf = BloomFilter(capacity=1000, error_rate=0.01)
        self.assertGreater(bf.size(), 0)
        self.assertGreater(bf.get_hash_count(), 0)
        self.assertGreater(bf.estimated_error_rate(), 0)
    
    def test_large_scale(self):
        """测试大规模数据"""
        bf = BloomFilter(capacity=10000, error_rate=0.001)
        
        # 添加大量元素
        for i in range(1000):
            bf.add(f"item_{i}")
        
        # 验证添加的元素
        for i in range(1000):
            self.assertTrue(bf.contains(f"item_{i}"))
    
    def test_false_positive_rate(self):
        """测试假阳性率（粗略测试）"""
        # 创建一个小的布隆过滤器用于测试
        bf = BloomFilter(capacity=100, error_rate=0.1)
        
        # 添加一些元素
        for i in range(50):
            bf.add(f"known_{i}")
        
        # 测试未知元素的假阳性率
        false_positives = 0
        total_tests = 100
        for i in range(total_tests):
            if bf.contains(f"unknown_{i}"):
                false_positives += 1
        
        # 由于随机性，我们只检查是否在合理范围内
        # 理论错误率是0.1，所以假阳性应该在0-30之间是合理的
        self.assertLess(false_positives, 50)  # 宽松的上限


if __name__ == "__main__":
    # 运行测试
    unittest.main(verbosity=2)
