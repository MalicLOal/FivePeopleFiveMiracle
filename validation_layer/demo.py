"""Run from project root: python demo.py"""
import json
from validation import validate_pipeline


def show(name, request, analysis):
    result = validate_pipeline(request, analysis)
    print(f"\n[{name}] {result['status']}")
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return result


def main():
    request = {"language": "python", "code": "print('hello')\nprint('world')"}
    good = {"summary": "분석 완료", "issues": [{"line": 1, "message": "예시 점검 항목", "severity": "low"}]}
    bad = {"summary": "", "issues": [{"line": 99, "message": "", "severity": "unknown"}]}
    passed = show("정상 데이터", request, good)
    failed = show("잘못된 데이터", request, bad)
    assert passed["valid"] and not failed["valid"]
    print("\n검증 계층 데모 성공: 정상 PASS / 오류 FAIL")


if __name__ == "__main__":
    main()
