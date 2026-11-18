# 검증 계층 (Validation Layer) - 최소 동작 확인용

기존 프로젝트에 추가할 수 있는 독립형 Python 검증 모듈입니다. 외부 패키지, Docker, Ollama가 없어도 데모와 단위 테스트를 실행할 수 있습니다.

## 구성

```text
validation/
  __init__.py
  validator.py
tests/
  test_validator.py
demo.py
README.md
```

## 실행 (프로젝트 최상위 폴더에서)

```bash
python demo.py
python -m unittest discover -s tests -v
```

Windows에서 `python` 명령을 찾지 못하면 `py demo.py` 및 `py -m unittest discover -s tests -v`를 시도하세요.

## 기존 프로그램과 연결

```python
from validation import validate_request, validate_analysis

request = {"language": "python", "code": "print('hello')"}
request_check = validate_request(request)
if not request_check["valid"]:
    print(request_check["errors"])
else:
    # 여기에 기존 Ollama/Qwen 분석 호출을 넣습니다.
    ai_result = {"summary": "분석 완료", "issues": []}
    result_check = validate_analysis(ai_result, request["code"])
    print(result_check)
```

**중요:** 현재 검증은 입력/결과의 **형식과 필수값**만 확인합니다. AI가 실제 오류를 정확히 찾았는지, 보안 취약점이 실재하는지는 검증하지 않습니다. 실제 프로젝트의 AI 응답 형식에 맞춰 변환하거나 필드를 조정해야 합니다.

## GitHub에 추가

ZIP 압축을 해제한 뒤 `validation`, `tests`, `demo.py`, `README.md`를 기존 저장소 루트에 복사합니다. 기존 README가 있다면 덮어쓰지 말고 이 문서를 `VALIDATION_README.md`로 저장하세요.

```bash
git add validation tests demo.py VALIDATION_README.md
git commit -m "Add basic validation layer and tests"
git push
```

README.md를 그대로 사용했다면 마지막 명령의 `VALIDATION_README.md`를 `README.md`로 바꾸세요.
