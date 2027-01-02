#!/usr/bin/env python3
"""Executa e apresenta os cenários de integração do WikiStudy Timefold Service.

Dependências: Python 3 (biblioteca padrão) e a API Timefold em execução.
Execute na raiz do repositório, depois de exportar TIMEFOLD_API_KEY.
"""

from __future__ import annotations

import json
import os
import sys
import time
from datetime import datetime, timedelta
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

BASE_URL = os.getenv("TIMEFOLD_BASE_URL", "http://localhost:8081").rstrip("/")
API_KEY = os.getenv("TIMEFOLD_API_KEY", "").strip()
POLL_INTERVAL = float(os.getenv("TIMEFOLD_POLL_INTERVAL", "2"))
POLL_TIMEOUT = float(os.getenv("TIMEFOLD_POLL_TIMEOUT", "150000000000"))
ENDPOINT = f"{BASE_URL}/v1/schedules"

CASES = {
    "test-payload-1.json": {
        "http": 202, "free_minutes": 240,
        "scheduled": {"concept-001", "concept-002", "concept-003", "concept-004"},
    },
    "test-payload-2.json": {
        "http": 202, "free_minutes": 0,
        "scheduled": {"concept-001", "concept-002", "concept-004"},
    },
    "test-payload-3.json": {
        "http": 202, "free_minutes": 255,
        "scheduled": {"concept-001", "concept-002", "concept-003", "concept-004"},
    },
    "test-payload-4.json": {"http": 202, "free_minutes": 60, "scheduled": {"concept-003"}},
    "test-payload-5.json": {"http": 400, "error_code": "TIMEFOLD-20001"},
    # Revisão diária.
    "test-payload-6.json": {
        "http": 202, "free_minutes": 120,
        "scheduled": {"concept-001", "concept-002", "concept-003", "concept-004"},
        "reviews": [("2027-01-04", "19:00"), ("2027-01-05", "07:00"), ("2027-01-06", "19:00")],
    },
    # Dia sim, dia não, com horário escolhido e um dia sem tempo.
    "test-payload-7.json": {
        "http": 202, "free_minutes": 15,
        "scheduled": {"concept-001", "concept-002", "concept-003", "concept-004"},
        "reviews": [("2027-01-04", "20:00"), ("2027-01-06", "SEM_DISPONIBILIDADE")],
    },
    # Horário de revisão em conflito com uma unidade fixada.
    "test-payload-8.json": {
        "http": 202, "free_minutes": 195,
        "scheduled": {"concept-001", "concept-002", "concept-003", "concept-004"},
        "reviews": [("2027-01-04", "HORARIO_OCUPADO"), ("2027-01-05", "07:00"), ("2027-01-06", "19:00")],
    },
}


def http_request(method: str, url: str, body: bytes | None = None) -> tuple[int, str]:
    headers = {"Accept": "application/json"}
    if API_KEY:
        headers["Authorization"] = f"Bearer {API_KEY}"
    if body is not None:
        headers["Content-Type"] = "application/json"

    request = Request(url, data=body, headers=headers, method=method)
    try:
        with urlopen(request, timeout=30) as response:
            return response.status, response.read().decode("utf-8", errors="replace")
    except HTTPError as error:
        return error.code, error.read().decode("utf-8", errors="replace")
    except URLError as error:
        raise RuntimeError(f"Não foi possível acessar {url}: {error}") from error


def parse_json(text: str, description: str) -> dict:
    try:
        value = json.loads(text)
    except json.JSONDecodeError as error:
        raise RuntimeError(f"Resposta inválida em {description}: {text}") from error
    if not isinstance(value, dict):
        raise RuntimeError(f"Resposta inesperada em {description}: {text}")
    return value


def as_datetime(value: str) -> datetime:
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def unit_is_scheduled(unit: dict) -> bool:
    duration = unit.get("allocatedDurationInMinutes") or 0
    return duration > 0 and bool(unit.get("startDateTime"))


def validate_solution(filename: str, payload: dict, result: dict) -> list[str]:
    errors: list[str] = []
    output = result.get("modelOutput") or {}
    output_units = output.get("units") or []
    input_units = payload["modelInput"]["units"]

    output_by_id = {unit.get("id"): unit for unit in output_units}
    input_by_id = {unit.get("id"): unit for unit in input_units}

    if set(output_by_id) != set(input_by_id):
        errors.append(
            "A resposta não contém exatamente as unidades enviadas "
            f"(entrada={sorted(input_by_id)}, saída={sorted(output_by_id)})."
        )
        return errors

    expected_scheduled = CASES[filename]["scheduled"]
    actual_scheduled = {
        unit_id for unit_id, unit in output_by_id.items() if unit_is_scheduled(unit)
    }
    if actual_scheduled != expected_scheduled:
        errors.append(
            "Unidades alocadas diferentes do esperado "
            f"(esperado={sorted(expected_scheduled)}, atual={sorted(actual_scheduled)})."
        )

    windows = [
        (as_datetime(day["startDateTime"]), as_datetime(day["endDateTime"]))
        for day in payload["modelInput"]["timeConfiguration"]["days"]
    ]

    scheduled_intervals: list[tuple[datetime, datetime, str]] = []
    starts: dict[str, datetime] = {}
    ends: dict[str, datetime] = {}

    for unit_id in sorted(actual_scheduled):
        unit_in = input_by_id[unit_id]
        unit_out = output_by_id[unit_id]
        start_text = unit_out.get("startDateTime")
        duration = unit_out.get("allocatedDurationInMinutes") or 0

        if not start_text or duration <= 0:
            errors.append(f"{unit_id}: alocação sem horário ou duração positiva.")
            continue

        start = as_datetime(start_text)
        end = start + timedelta(minutes=duration)
        starts[unit_id] = start
        ends[unit_id] = end
        scheduled_intervals.append((start, end, unit_id))

        minimum = unit_in["minDurationInMinutes"]
        if duration < minimum:
            errors.append(f"{unit_id}: duração {duration} menor que o mínimo {minimum}.")
        elif (duration - minimum) % 15 != 0:
            errors.append(f"{unit_id}: duração não respeita incrementos de 15 minutos.")

        if not any(start >= window_start and end <= window_end for window_start, window_end in windows):
            errors.append(f"{unit_id}: intervalo fora das janelas de disponibilidade.")

    scheduled_intervals.sort(key=lambda item: item[0])
    for previous, current in zip(scheduled_intervals, scheduled_intervals[1:]):
        if previous[1] > current[0]:
            errors.append(
                f"Sobreposição entre {previous[2]} e {current[2]} "
                f"({previous[0].isoformat()}–{previous[1].isoformat()} / "
                f"{current[0].isoformat()}–{current[1].isoformat()})."
            )

    for unit_id in actual_scheduled:
        for prerequisite_id in input_by_id[unit_id].get("prerequisiteIds") or []:
            if prerequisite_id not in actual_scheduled:
                errors.append(f"{unit_id}: pré-requisito {prerequisite_id} não foi alocado.")
            elif ends[prerequisite_id] > starts[unit_id]:
                errors.append(f"{unit_id}: começa antes do término do pré-requisito {prerequisite_id}.")

    # Confere a preferência curricular entre unidades irmãs agendadas.
    scheduled_ids = sorted(actual_scheduled)
    for index, first_id in enumerate(scheduled_ids):
        for second_id in scheduled_ids[index + 1 :]:
            first = input_by_id[first_id]["curriculumPosition"]
            second = input_by_id[second_id]["curriculumPosition"]
            comparison = None

            same_module = (
                first["areaId"] == second["areaId"]
                and first["moduleId"] == second["moduleId"]
            )
            if same_module and first["themeId"] != second["themeId"]:
                comparison = (first["themeOrder"], second["themeOrder"])
            elif same_module and first["themeId"] == second["themeId"]:
                if first["thematicUnitId"] != second["thematicUnitId"]:
                    comparison = (first["thematicUnitOrder"], second["thematicUnitOrder"])
                elif first["topicId"] != second["topicId"]:
                    comparison = (first["topicOrder"], second["topicOrder"])

            if comparison and comparison[0] != comparison[1]:
                earlier_id, later_id = (
                    (first_id, second_id)
                    if comparison[0] < comparison[1]
                    else (second_id, first_id)
                )
                if starts[earlier_id] > starts[later_id]:
                    errors.append(
                        "Sequência curricular invertida entre "
                        f"{earlier_id} e {later_id}."
                    )

    # As unidades fixadas devem preservar horário e duração.
    for unit_in in input_units:
        if not unit_in.get("pinned"):
            continue
        unit_id = unit_in["id"]
        unit_out = output_by_id[unit_id]
        expected_start = as_datetime(unit_in["startDateTime"])
        actual_start_text = unit_out.get("startDateTime")
        expected_duration = unit_in.get("allocatedDurationInMinutes")
        if expected_duration is None:
            expected_duration = unit_in["minDurationInMinutes"]

        if not actual_start_text or as_datetime(actual_start_text) != expected_start:
            errors.append(f"{unit_id}: horário da unidade fixada não foi preservado.")
        if unit_out.get("allocatedDurationInMinutes") != expected_duration:
            errors.append(f"{unit_id}: duração da unidade fixada não foi preservada.")
        if unit_out.get("pinned") is not True:
            errors.append(f"{unit_id}: indicador pinned não foi preservado.")

    errors.extend(validate_reviews(filename, output, scheduled_intervals))

    expected_free = CASES[filename]["free_minutes"]
    if output.get("freeMinutes") != expected_free:
        errors.append(
            f"Tempo livre diferente do esperado (esperado={expected_free}, atual={output.get('freeMinutes')})."
        )

    return errors


def validate_reviews(filename: str, output: dict, unit_intervals: list) -> list[str]:
    """Confere dias, horários e motivos das revisões e a ausência de conflito."""
    errors: list[str] = []
    reviews = output.get("reviews") or []

    actual = [
        (
            review.get("date"),
            review["startDateTime"][11:16] if review.get("startDateTime") else review.get("reason"),
        )
        for review in reviews
    ]
    expected = CASES[filename].get("reviews", [])
    if actual != expected:
        errors.append(f"Revisões diferentes do esperado (esperado={expected}, atual={actual}).")

    for review in reviews:
        if not review.get("startDateTime"):
            continue
        start = as_datetime(review["startDateTime"])
        end = start + timedelta(minutes=review["durationInMinutes"])
        for unit_start, unit_end, unit_id in unit_intervals:
            if start < unit_end and unit_start < end:
                errors.append(f"Revisão de {review.get('date')} sobrepõe {unit_id}.")

    return errors


def format_datetime(value: str | None) -> str:
    if not value:
        return "—"
    return as_datetime(value).strftime("%d/%m/%Y %H:%M")


def print_table(headers: list[str], rows: list[list[str]]) -> None:
    """Imprime uma tabela alinhada sem dependências externas."""
    widths = [len(header) for header in headers]
    for row in rows:
        for index, value in enumerate(row):
            widths[index] = max(widths[index], len(value))

    separator = "+-" + "-+-".join("-" * width for width in widths) + "-+"
    print(separator)
    print("| " + " | ".join(header.ljust(widths[i]) for i, header in enumerate(headers)) + " |")
    print(separator)
    for row in rows:
        print("| " + " | ".join(value.ljust(widths[i]) for i, value in enumerate(row)) + " |")
    print(separator)


def print_schedule_table(filename: str, payload: dict, result: dict) -> None:
    """Mostra horário, duração, prioridade e situação de cada unidade."""
    metadata = result.get("metadata") or {}
    output_units = (result.get("modelOutput") or {}).get("units") or []
    output_by_id = {unit.get("id"): unit for unit in output_units}
    input_units = payload["modelInput"]["units"]

    scheduled = []
    unscheduled = []
    missing = []

    for unit_in in input_units:
        unit_id = unit_in["id"]
        unit_out = output_by_id.get(unit_id)
        if unit_out is None:
            missing.append((unit_in, None))
        elif unit_is_scheduled(unit_out):
            scheduled.append((unit_in, unit_out))
        else:
            unscheduled.append((unit_in, unit_out))

    scheduled.sort(key=lambda pair: as_datetime(pair[1]["startDateTime"]))
    unscheduled.sort(key=lambda pair: (-pair[0].get("priority", 0), pair[0]["id"]))

    rows: list[list[str]] = []
    for unit_in, unit_out in scheduled:
        start_text = unit_out.get("startDateTime")
        duration = unit_out.get("allocatedDurationInMinutes") or 0
        end = as_datetime(start_text) + timedelta(minutes=duration)
        unit_type = "FIXADA" if unit_in.get("pinned") else "LIVRE"
        rows.append([
            unit_in["id"],
            str(unit_in.get("priority", "—")),
            format_datetime(start_text),
            end.strftime("%d/%m/%Y %H:%M"),
            f"{duration} min",
            unit_type,
            "ALOCADA",
        ])

    for unit_in, unit_out in unscheduled:
        unit_type = "FIXADA" if unit_in.get("pinned") else "LIVRE"
        rows.append([
            unit_in["id"],
            str(unit_in.get("priority", "—")),
            "—",
            "—",
            "—",
            unit_type,
            "NÃO ALOCADA",
        ])

    for unit_in, _ in missing:
        rows.append([
            unit_in["id"],
            str(unit_in.get("priority", "—")),
            "—",
            "—",
            "—",
            "FIXADA" if unit_in.get("pinned") else "LIVRE",
            "AUSENTE NA RESPOSTA",
        ])

    total_priority = sum(int(unit.get("priority", 0)) for unit in input_units)
    allocated_priority = sum(
        int(unit_in.get("priority", 0)) for unit_in, _ in scheduled
    )
    pending_priority = total_priority - allocated_priority

    print("\n" + "=" * 100)
    print(f"{filename} | {metadata.get('solverStatus', 'STATUS INDISPONÍVEL')}")
    print(f"Score: {metadata.get('score', 'indisponível')}")
    print(
        f"Unidades alocadas: {len(scheduled)}/{len(input_units)} | "
        f"Prioridade alocada: {allocated_priority}/{total_priority} | "
        f"Prioridade não alocada: {pending_priority}"
    )
    print("=" * 100)

    for review in (result.get("modelOutput") or {}).get("reviews") or []:
        if review.get("startDateTime"):
            when = f"{format_datetime(review['startDateTime'])} ({review['durationInMinutes']} min)"
        else:
            when = review.get("reason")
        print(f"Revisão {review.get('date')}: {when}")

    output = result.get("modelOutput") or {}
    print(f"Tempo livre: {output.get('freeMinutes')} min")
    for gap in output.get("freeTime") or []:
        print(
            f"  {format_datetime(gap['startDateTime'])} até {format_datetime(gap['endDateTime'])} "
            f"({gap['durationInMinutes']} min)"
        )

    print_table(
        ["UNIDADE", "PRIORIDADE", "INÍCIO", "TÉRMINO", "DURAÇÃO", "TIPO", "SITUAÇÃO"],
        rows,
    )


def main() -> int:
    if not API_KEY:
        print("ERRO: TIMEFOLD_API_KEY não está definida.")
        print("Execute: set -a && source .env && set +a")
        return 2

    if POLL_INTERVAL <= 0 or POLL_TIMEOUT <= 0:
        print("ERRO: TIMEFOLD_POLL_INTERVAL e TIMEFOLD_POLL_TIMEOUT devem ser positivos.")
        return 2

    payloads: dict[str, dict] = {}
    for filename in CASES:
        path = Path(filename)
        if not path.is_file():
            print(f"ERRO: arquivo não encontrado: {path.resolve()}")
            return 2
        try:
            payloads[filename] = json.loads(path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as error:
            print(f"ERRO: JSON inválido em {filename}: {error}")
            return 2

    print(f"API: {ENDPOINT}")
    print(f"Enviando {len(CASES)} payloads...\n")

    accepted: dict[str, str] = {}
    failures: list[str] = []

    # Submete todos os datasets antes de aguardar, permitindo execução concorrente.
    for filename, expectation in CASES.items():
        body = Path(filename).read_bytes()
        try:
            status, response_text = http_request("POST", ENDPOINT, body)
        except RuntimeError as error:
            failures.append(f"{filename}: {error}")
            print(f"[FALHA] {filename}: {error}")
            continue

        response = parse_json(response_text, f"POST {filename}")
        if status != expectation["http"]:
            message = f"HTTP {status}; esperado HTTP {expectation['http']}. Resposta: {response_text}"
            failures.append(f"{filename}: {message}")
            print(f"[FALHA] {filename}: {message}")
            continue

        if status == 400:
            if response.get("code") != expectation["error_code"]:
                message = f"Código de erro inesperado: {response.get('code')!r}."
                failures.append(f"{filename}: {message}")
                print(f"[FALHA] {filename}: {message}")
            else:
                print(f"[OK] {filename}: HTTP 400, {response['code']} (conflito rejeitado).")
            continue

        dataset_id = response.get("id")
        if not dataset_id:
            message = f"HTTP 202 sem identificador de dataset: {response_text}"
            failures.append(f"{filename}: {message}")
            print(f"[FALHA] {filename}: {message}")
            continue

        accepted[filename] = dataset_id
        print(f"[OK] {filename}: HTTP 202, dataset {dataset_id}.")

    final_results: dict[str, dict] = {}
    if accepted:
        print("\nAguardando os planejamentos terminarem...")
        pending = set(accepted)
        last_status: dict[str, str] = {}
        deadline = time.monotonic() + POLL_TIMEOUT

        while pending and time.monotonic() < deadline:
            for filename in list(pending):
                dataset_id = accepted[filename]
                try:
                    status, response_text = http_request(
                        "GET", f"{ENDPOINT}/{dataset_id}"
                    )
                except RuntimeError as error:
                    failures.append(f"{filename}: erro na consulta: {error}")
                    pending.remove(filename)
                    continue

                if status != 200:
                    failures.append(
                        f"{filename}: GET retornou HTTP {status}: {response_text}"
                    )
                    pending.remove(filename)
                    continue

                result = parse_json(response_text, f"GET {filename}")
                metadata = result.get("metadata") or {}
                solver_status = metadata.get("solverStatus") or result.get("solverStatus")

                if solver_status != last_status.get(filename):
                    print(f"  {filename}: {solver_status or 'status indisponível'}")
                    last_status[filename] = solver_status

                if solver_status == "SOLVING_COMPLETED":
                    final_results[filename] = result
                    pending.remove(filename)
                elif solver_status == "SOLVING_FAILED":
                    failures.append(f"{filename}: Solver terminou com SOLVING_FAILED.")
                    final_results[filename] = result
                    pending.remove(filename)

            if pending:
                time.sleep(POLL_INTERVAL)

        for filename in sorted(pending):
            failures.append(
                f"{filename}: tempo limite de {POLL_TIMEOUT:.0f}s excedido; "
                "o Solver ainda não terminou."
            )

    # Apresenta uma tabela para cada cenário que terminou, incluindo as prioridades.
    for filename in CASES:
        result = final_results.get(filename)
        if result is None:
            continue

        metadata = result.get("metadata") or {}
        if metadata.get("solverStatus") != "SOLVING_COMPLETED":
            continue

        errors = validate_solution(filename, payloads[filename], result)
        if errors:
            for error in errors:
                failures.append(f"{filename}: {error}")
                print(f"[FALHA] {filename}: {error}")
        else:
            score = metadata.get("score", "score indisponível")
            print(f"[OK] {filename}: SOLVING_COMPLETED; alocações e restrições verificadas; score {score}.")

        print_schedule_table(filename, payloads[filename], result)

    print("\n================ RESULTADO FINAL ================")
    if failures:
        print(f"FALHA: {len(failures)} problema(s) encontrado(s).")
        for failure in failures:
            print(f" - {failure}")
        return 1

    print("SUCESSO: todos os cenários passaram.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("\nExecução interrompida pelo usuário.")
        sys.exit(130)
