"""Exact Task Scheduling Engine for minimizing makespan with precedence and worker constraints."""

from __future__ import annotations

from collections import deque
from typing import Any


def _is_valid_int(value: Any) -> bool:
    """Return True if value is an int and not a bool."""
    return isinstance(value, int) and not isinstance(value, bool)


def _validate_inputs(
    tasks: list[dict], workers: dict[str, int]
) -> tuple[list[dict[str, Any]], dict[str, int]]:
    """Validate tasks and workers without mutating inputs.

    Returns normalized internal copies for solving.
    """
    if not isinstance(workers, dict):
        raise ValueError("workers must be a dict mapping worker IDs to start times.")
    if not isinstance(tasks, list):
        raise ValueError("tasks must be a list of task dicts.")

    validated_workers: dict[str, int] = {}
    for w_id, start_time in workers.items():
        if not isinstance(w_id, str) or not w_id:
            raise ValueError(f"Invalid worker ID: {w_id!r}.")
        if not _is_valid_int(start_time) or start_time < 0:
            raise ValueError(
                f"Worker {w_id!r} start time must be a non-negative integer (got {start_time!r})."
            )
        validated_workers[w_id] = start_time

    if not tasks:
        return [], validated_workers

    required_keys = {"id", "duration", "dependencies", "allowed_workers"}
    seen_ids: set[str] = set()
    validated_tasks: list[dict[str, Any]] = []

    for idx, task in enumerate(tasks):
        if not isinstance(task, dict):
            raise ValueError(f"Task at index {idx} must be a dict.")
        missing = required_keys - task.keys()
        if missing:
            raise ValueError(f"Task at index {idx} is missing keys: {sorted(missing)}.")

        t_id = task["id"]
        if not isinstance(t_id, str) or not t_id:
            raise ValueError(f"Invalid task ID: {t_id!r}.")
        if t_id in seen_ids:
            raise ValueError(f"Duplicate task ID: {t_id!r}.")
        seen_ids.add(t_id)

        duration = task["duration"]
        if not _is_valid_int(duration) or duration <= 0:
            raise ValueError(
                f"Task {t_id!r} duration must be a positive integer (got {duration!r})."
            )

        deps = task["dependencies"]
        if not isinstance(deps, (list, tuple, set)):
            raise ValueError(f"Task {t_id!r} dependencies must be a sequence.")

        allowed = task["allowed_workers"]
        if not isinstance(allowed, (list, tuple, set)):
            raise ValueError(f"Task {t_id!r} allowed_workers must be a sequence.")

        # Deduplicate while preserving order
        allowed_unique: list[str] = []
        seen_w: set[str] = set()
        for w in allowed:
            if w not in validated_workers:
                raise ValueError(
                    f"Task {t_id!r} references non-existent worker {w!r} in allowed_workers."
                )
            if w not in seen_w:
                seen_w.add(w)
                allowed_unique.append(w)

        if not allowed_unique:
            raise ValueError(f"Task {t_id!r} has no valid allowed workers.")

        deps_unique: list[str] = []
        seen_d: set[str] = set()
        for d in deps:
            if not isinstance(d, str):
                raise ValueError(f"Task {t_id!r} has invalid dependency ID {d!r}.")
            if d not in seen_d:
                seen_d.add(d)
                deps_unique.append(d)

        validated_tasks.append(
            {
                "id": t_id,
                "duration": duration,
                "dependencies": deps_unique,
                "allowed_workers": allowed_unique,
            }
        )

    # Validate dependencies exist and check for cycles using Kahn's algorithm
    id_to_idx = {t["id"]: i for i, t in enumerate(validated_tasks)}
    in_degree = [0] * len(validated_tasks)
    dependents: list[list[int]] = [[] for _ in validated_tasks]

    for i, t in enumerate(validated_tasks):
        for dep_id in t["dependencies"]:
            if dep_id not in id_to_idx:
                raise ValueError(
                    f"Task {t['id']!r} has non-existent dependency {dep_id!r}."
                )
            dep_idx = id_to_idx[dep_id]
            if dep_idx == i:
                raise ValueError(
                    f"Circular dependency detected involving task {t['id']!r}."
                )
            dependents[dep_idx].append(i)
            in_degree[i] += 1

    queue = deque(i for i, deg in enumerate(in_degree) if deg == 0)
    visited_count = 0
    while queue:
        u = queue.popleft()
        visited_count += 1
        for v in dependents[u]:
            in_degree[v] -= 1
            if in_degree[v] == 0:
                queue.append(v)

    if visited_count != len(validated_tasks):
        raise ValueError("Circular dependency detected among tasks.")

    return validated_tasks, validated_workers


def _water_fill_bound(free_times: list[int], remaining_work: int) -> int:
    """Compute minimum possible completion time to distribute remaining_work across free_times."""
    if remaining_work <= 0:
        return 0
    sorted_f = sorted(free_times)
    k = len(sorted_f)
    if k == 0:
        return 0

    prefix_sum = 0
    for idx, f in enumerate(sorted_f):
        prefix_sum += f
        next_f = sorted_f[idx + 1] if idx + 1 < k else None
        count = idx + 1
        total = prefix_sum + remaining_work
        # Ceiling division: (total + count - 1) // count
        level = (total + count - 1) // count
        if next_f is None or level <= next_f:
            return level
    return (prefix_sum + remaining_work + k - 1) // k


def solve(tasks: list[dict], workers: dict[str, int]) -> dict:
    """Find an exact minimum-makespan schedule for the given tasks and workers.

    Args:
        tasks: List of task dictionaries with keys 'id', 'duration',
            'dependencies', and 'allowed_workers'.
        workers: Mapping from worker ID to earliest available start time (>= 0).

    Returns:
        Dictionary with 'makespan' (int) and 'schedule' (list of dicts with
        'task_id', 'worker', 'start', 'end').

    Raises:
        ValueError: If any input constraint is violated.
    """
    norm_tasks, norm_workers = _validate_inputs(tasks, workers)

    if not norm_tasks:
        return {"makespan": 0, "schedule": []}

    n = len(norm_tasks)
    worker_ids = list(norm_workers.keys())
    m = len(worker_ids)
    worker_to_idx = {w_id: i for i, w_id in enumerate(worker_ids)}
    worker_init_free = [norm_workers[w_id] for w_id in worker_ids]

    id_to_idx = {t["id"]: i for i, t in enumerate(norm_tasks)}
    durations = [t["duration"] for t in norm_tasks]
    preds = [[id_to_idx[d] for d in t["dependencies"]] for t in norm_tasks]
    pred_masks = [0] * n
    succs: list[list[int]] = [[] for _ in range(n)]
    allowed_w_indices = [[worker_to_idx[w] for w in t["allowed_workers"]] for t in norm_tasks]
    allowed_w_masks = [0] * n

    for i in range(n):
        mask = 0
        for p in preds[i]:
            mask |= 1 << p
            succs[p].append(i)
        pred_masks[i] = mask
        w_mask = 0
        for w_idx in allowed_w_indices[i]:
            w_mask |= 1 << w_idx
        allowed_w_masks[i] = w_mask

    # Topological order & tail (longest path from task i to any sink, including duration[i])
    in_deg = [len(preds[i]) for i in range(n)]
    q = deque(i for i in range(n) if in_deg[i] == 0)
    topo_order: list[int] = []
    while q:
        u = q.popleft()
        topo_order.append(u)
        for v in succs[u]:
            in_deg[v] -= 1
            if in_deg[v] == 0:
                q.append(v)

    tail = [0] * n
    for u in reversed(topo_order):
        max_succ_tail = 0
        for v in succs[u]:
            if tail[v] > max_succ_tail:
                max_succ_tail = tail[v]
        tail[u] = durations[u] + max_succ_tail

    # Initial upper bound via greedy list scheduling (prioritize largest tail, then earliest start)
    def _greedy_upper_bound() -> tuple[int, list[tuple[int, int, int, int]]]:
        w_free = worker_init_free[:]
        t_end = [0] * n
        scheduled = 0
        sched_list: list[tuple[int, int, int, int]] = []
        all_mask = (1 << n) - 1
        while scheduled != all_mask:
            candidates = []
            for i in range(n):
                if not (scheduled & (1 << i)) and (pred_masks[i] & scheduled) == pred_masks[i]:
                    dep_ready = 0
                    for p in preds[i]:
                        if t_end[p] > dep_ready:
                            dep_ready = t_end[p]
                    best_w = -1
                    best_s = -1
                    for w_idx in allowed_w_indices[i]:
                        s = w_free[w_idx] if w_free[w_idx] > dep_ready else dep_ready
                        if best_w == -1 or s < best_s:
                            best_s = s
                            best_w = w_idx
                    candidates.append((best_s, -tail[i], i, best_w))
            candidates.sort()
            s, _, t_idx, w_idx = candidates[0]
            e = s + durations[t_idx]
            w_free[w_idx] = e
            t_end[t_idx] = e
            scheduled |= 1 << t_idx
            sched_list.append((t_idx, w_idx, s, e))
        makespan = max(item[3] for item in sched_list)
        return makespan, sched_list

    best_makespan, best_raw_schedule = _greedy_upper_bound()

    # Exact Branch and Bound over canonical active schedules
    # Canonical order: tasks are added in strictly increasing (start_time, task_idx) order.
    worker_free = worker_init_free[:]
    task_end = [0] * n
    current_schedule: list[tuple[int, int, int, int]] = []
    all_done_mask = (1 << n) - 1

    def _lower_bound(scheduled_mask: int, current_max_end: int) -> int:
        rem_work = 0
        rem_w_mask = 0
        est = [0] * n
        lb = current_max_end

        for u in topo_order:
            if scheduled_mask & (1 << u):
                continue
            rem_work += durations[u]
            rem_w_mask |= allowed_w_masks[u]

            min_w = None
            for w_idx in allowed_w_indices[u]:
                wf = worker_free[w_idx]
                if min_w is None or wf < min_w:
                    min_w = wf

            dep_ready = 0
            for p in preds[u]:
                p_end = task_end[p] if (scheduled_mask & (1 << p)) else (est[p] + durations[p])
                if p_end > dep_ready:
                    dep_ready = p_end

            u_est = min_w if min_w > dep_ready else dep_ready
            est[u] = u_est
            u_end = u_est + durations[u]
            if u_end > lb:
                lb = u_end
                if lb >= best_makespan:
                    return lb

        active_free = [worker_free[w_idx] for w_idx in range(m) if rem_w_mask & (1 << w_idx)]
        wf_lb = _water_fill_bound(active_free, rem_work)
        return wf_lb if wf_lb > lb else lb

    def _dfs(
        scheduled_mask: int,
        current_max_end: int,
        last_start: int,
        last_task_idx: int,
    ) -> None:
        nonlocal best_makespan, best_raw_schedule

        if scheduled_mask == all_done_mask:
            if current_max_end < best_makespan:
                best_makespan = current_max_end
                best_raw_schedule = current_schedule[:]
            return

        if _lower_bound(scheduled_mask, current_max_end) >= best_makespan:
            return

        # Gather all valid canonical next moves (task_idx, worker_idx, start)
        moves: list[tuple[int, int, int, int]] = []
        for i in range(n):
            if scheduled_mask & (1 << i):
                continue
            if (pred_masks[i] & scheduled_mask) != pred_masks[i]:
                continue

            dep_ready = 0
            for p in preds[i]:
                if task_end[p] > dep_ready:
                    dep_ready = task_end[p]

            dur_i = durations[i]
            tail_i = tail[i]
            for w_idx in allowed_w_indices[i]:
                wf = worker_free[w_idx]
                s = wf if wf > dep_ready else dep_ready
                # Canonical ordering: (s, i) > (last_start, last_task_idx)
                if s < last_start or (s == last_start and i <= last_task_idx):
                    continue
                if s + tail_i >= best_makespan:
                    continue
                # Sort by earliest start, then critical path (larger tail first)
                moves.append((s, -tail_i, i, w_idx))

        moves.sort()

        for s, _, t_idx, w_idx in moves:
            e = s + durations[t_idx]
            if e >= best_makespan:
                continue

            prev_wf = worker_free[w_idx]
            worker_free[w_idx] = e
            task_end[t_idx] = e
            current_schedule.append((t_idx, w_idx, s, e))

            new_max = current_max_end if current_max_end >= e else e
            _dfs(scheduled_mask | (1 << t_idx), new_max, s, t_idx)

            current_schedule.pop()
            worker_free[w_idx] = prev_wf
            task_end[t_idx] = 0

    _dfs(0, 0, 0, -1)

    formatted_schedule = [
        {
            "task_id": norm_tasks[t_idx]["id"],
            "worker": worker_ids[w_idx],
            "start": s,
            "end": e,
        }
        for t_idx, w_idx, s, e in sorted(best_raw_schedule, key=lambda x: (x[2], norm_tasks[x[0]]["id"]))
    ]

    return {
        "makespan": best_makespan,
        "schedule": formatted_schedule,
    }
