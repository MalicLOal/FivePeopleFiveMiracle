import unittest
from validation import validate_request, validate_analysis, validate_pipeline


class ValidationTests(unittest.TestCase):
    def setUp(self):
        self.request = {"language": "python", "code": "x = 1\nprint(x)"}
        self.analysis = {"summary": "검증 완료", "issues": [{"line": 2, "message": "점검", "severity": "low"}]}

    def test_valid_request(self):
        self.assertTrue(validate_request(self.request)["valid"])

    def test_empty_code(self):
        self.assertFalse(validate_request({"language": "python", "code": " "})["valid"])

    def test_unknown_language(self):
        self.assertFalse(validate_request({"language": "unknown", "code": "hello"})["valid"])

    def test_valid_analysis(self):
        self.assertTrue(validate_analysis(self.analysis, self.request["code"])["valid"])

    def test_invalid_line(self):
        analysis = {"summary": "완료", "issues": [{"line": 99, "message": "오류", "severity": "high"}]}
        self.assertFalse(validate_analysis(analysis, self.request["code"])["valid"])

    def test_invalid_severity(self):
        analysis = {"summary": "완료", "issues": [{"line": 1, "message": "오류", "severity": "wrong"}]}
        self.assertFalse(validate_analysis(analysis)["valid"])

    def test_pipeline(self):
        self.assertTrue(validate_pipeline(self.request, self.analysis)["valid"])

    def test_empty_issues_allowed(self):
        self.assertTrue(validate_analysis({"summary": "문제 없음", "issues": []})["valid"])


if __name__ == "__main__":
    unittest.main()
