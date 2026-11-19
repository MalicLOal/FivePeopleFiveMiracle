"""Dependency-free validation layer for an AI code analysis service."""

SUPPORTED_LANGUAGES = {"python", "java", "c"}
MAX_CODE_LENGTH = 100_000


def _result(errors):
    return {"valid": not errors, "status": "PASS" if not errors else "FAIL", "errors": errors}


def validate_request(data):
    """Validate an analysis request: {language: str, code: str}."""
    if not isinstance(data, dict):
        return _result(["요청 데이터는 JSON 객체(dict)여야 합니다."])
    errors = []
    language = data.get("language")
    code = data.get("code")
    if not isinstance(language, str) or language.lower() not in SUPPORTED_LANGUAGES:
        errors.append("지원하지 않는 언어입니다. 지원 언어: python, java, c")
    if not isinstance(code, str) or not code.strip():
        errors.append("분석할 코드가 비어 있거나 문자열이 아닙니다.")
    elif len(code) > MAX_CODE_LENGTH:
        errors.append(f"코드 길이는 {MAX_CODE_LENGTH}자를 초과할 수 없습니다.")
    return _result(errors)


def validate_analysis(data, code=None):
    """Validate the STRUCTURE of an AI result, not factual correctness.

    Expected result: {summary: str, issues: [{line: int, message: str, severity: str}]}
    """
    if not isinstance(data, dict):
        return _result(["분석 결과는 JSON 객체(dict)여야 합니다."])
    errors = []
    summary = data.get("summary")
    if not isinstance(summary, str) or not summary.strip():
        errors.append("summary는 비어 있지 않은 문자열이어야 합니다.")
    issues = data.get("issues")
    if not isinstance(issues, list):
        errors.append("issues는 배열(list)이어야 합니다.")
        return _result(errors)
    max_line = len(code.splitlines()) if isinstance(code, str) else None
    for index, issue in enumerate(issues):
        prefix = f"issues[{index}]"
        if not isinstance(issue, dict):
            errors.append(f"{prefix}는 객체(dict)여야 합니다.")
            continue
        line = issue.get("line")
        if type(line) is not int or line < 1 or (max_line is not None and line > max_line):
            errors.append(f"{prefix}.line은 실제 코드 범위 내의 양의 정수여야 합니다.")
        if not isinstance(issue.get("message"), str) or not issue["message"].strip():
            errors.append(f"{prefix}.message는 비어 있지 않은 문자열이어야 합니다.")
        if issue.get("severity") not in ("low", "medium", "high", "critical"):
            errors.append(f"{prefix}.severity는 low, medium, high, critical 중 하나여야 합니다.")
    return _result(errors)


def validate_pipeline(request, analysis):
    """Combine input and AI-result validation into one report."""
    input_result = validate_request(request)
    code = request.get("code") if isinstance(request, dict) else None
    analysis_result = validate_analysis(analysis, code)
    errors = ["입력: " + e for e in input_result["errors"]]
    errors += ["분석 결과: " + e for e in analysis_result["errors"]]
    return {**_result(errors), "checks": {"request": input_result, "analysis": analysis_result}}
