"""Unit tests for the Task Scheduling Engine (scheduler.py)."""

import copy
import time
import unittest

from scheduler import solve


def assert_valid_schedule(
    test_case: unittest.TestCase,
    tasks: list[dict],
    workers: dict[str, int],
    result: dict,
) -> None:
    """Verify that result satisfies all scheduling business rules."""
    test_case.assertIn("makespan", result)
    test_case.assertIn("schedule", result)
    schedule = result["schedule"]
    makespan = result["makespan"]

    if not tasks:
        test_case.assertEqual(makespan, 0)
        test_case.assertEqual(schedule, [])
        return

    task_map = {t["id"]: t for t in tasks}
    test_case.assertEqual(len(schedule), len(tasks))

    scheduled_by_id: dict[str, dict] = {}
    worker_intervals: dict[str, list[tuple[int, int, str]]] = {w: [] for w in workers}

    for entry in schedule:
        t_id = entry["task_id"]
        w_id = entry["worker"]
        start = entry["start"]
        end = entry["end"]

        test_case.assertIn(t_id, task_map)
        test_case.assertNotIn(t_id, scheduled_by_id, f"Task {t_id} scheduled more than once.")
        scheduled_by_id[t_id] = entry

        task = task_map[t_id]
        test_case.assertIn(w_id, task["allowed_workers"])
        test_case.assertGreaterEqual(start, workers[w_id])
        test_case.assertEqual(end, start + task["duration"])
        worker_intervals[w_id].append((start, end, t_id))

    # Check all tasks scheduled
    test_case.assertEqual(set(scheduled_by_id.keys()), set(task_map.keys()))

    # Check dependencies
    for t in tasks:
        t_start = scheduled_by_id[t["id"]]["start"]
        for dep_id in t["dependencies"]:
            dep_end = scheduled_by_id[dep_id]["end"]
            test_case.assertGreaterEqual(
                t_start,
                dep_end,
                f"Task {t['id']} starts at {t_start} before dependency {dep_id} ends at {dep_end}.",
            )

    # Check no overlap per worker
    for w_id, intervals in worker_intervals.items():
        intervals.sort()
        for i in range(1, len(intervals)):
            prev_s, prev_e, prev_t = intervals[i - 1]
            curr_s, curr_e, curr_t = intervals[i]
            test_case.assertGreaterEqual(
                curr_s,
                prev_e,
                f"Worker {w_id} overlaps {prev_t} [{prev_s},{prev_e}] and {curr_t} [{curr_s},{curr_e}].",
            )

    # Check makespan equals max end time
    expected_makespan = max(entry["end"] for entry in schedule)
    test_case.assertEqual(makespan, expected_makespan)


class TestTaskScheduler(unittest.TestCase):
    """Test suite for scheduler.solve."""

    def test_01_sample_dataset_optimal(self) -> None:
        """Sample dataset from benchmark specification should achieve optimal makespan 12."""
        tasks = [
            {"id": "A", "duration": 3, "dependencies": [], "allowed_workers": ["W1", "W2"]},
            {"id": "B", "duration": 2, "dependencies": [], "allowed_workers": ["W1"]},
            {"id": "C", "duration": 4, "dependencies": ["A"], "allowed_workers": ["W1", "W2"]},
            {"id": "D", "duration": 2, "dependencies": ["A", "B"], "allowed_workers": ["W2"]},
            {"id": "E", "duration": 3, "dependencies": ["C", "D"], "allowed_workers": ["W1", "W2"]},
            {"id": "F", "duration": 2, "dependencies": ["B"], "allowed_workers": ["W1", "W2"]},
            {"id": "G", "duration": 1, "dependencies": ["E", "F"], "allowed_workers": ["W1"]},
        ]
        workers = {"W1": 0, "W2": 1}

        result = solve(tasks, workers)
        assert_valid_schedule(self, tasks, workers, result)
        self.assertEqual(result["makespan"], 12)

    def test_02_empty_tasks(self) -> None:
        """Empty task list with valid workers returns makespan 0 and empty schedule."""
        workers = {"W1": 0, "W2": 3}
        result = solve([], workers)
        self.assertEqual(result, {"makespan": 0, "schedule": []})

    def test_03_input_not_mutated(self) -> None:
        """Input tasks and workers must not be mutated by solve."""
        tasks = [
            {"id": "T1", "duration": 2, "dependencies": [], "allowed_workers": ["W1", "W2"]},
            {"id": "T2", "duration": 3, "dependencies": ["T1"], "allowed_workers": ["W2"]},
        ]
        workers = {"W1": 0, "W2": 2}
        tasks_copy = copy.deepcopy(tasks)
        workers_copy = copy.deepcopy(workers)

        result = solve(tasks, workers)
        assert_valid_schedule(self, tasks, workers, result)
        self.assertEqual(tasks, tasks_copy)
        self.assertEqual(workers, workers_copy)

    def test_04_greedy_suboptimal_case(self) -> None:
        """Case where greedy earliest-finish-time fails: optimal must delay/place T1 on W2."""
        # W1 starts at 0, W2 starts at 1.
        # T1 (dur 2, W1 or W2) vs T2 (dur 5, W1 only).
        # Greedy EFT puts T1 on W1 at [0, 2], forcing T2 onto W1 at [2, 7] -> makespan 7.
        # Optimal puts T2 on W1 at [0, 5] and T1 on W2 at [1, 3] -> makespan 5.
        tasks = [
            {"id": "T1", "duration": 2, "dependencies": [], "allowed_workers": ["W1", "W2"]},
            {"id": "T2", "duration": 5, "dependencies": [], "allowed_workers": ["W1"]},
        ]
        workers = {"W1": 0, "W2": 1}

        result = solve(tasks, workers)
        assert_valid_schedule(self, tasks, workers, result)
        self.assertEqual(result["makespan"], 5)

    def test_05_multi_level_dependencies(self) -> None:
        """Multi-level diamond DAG with 5 levels of dependencies."""
        tasks = [
            {"id": "L1", "duration": 2, "dependencies": [], "allowed_workers": ["W1"]},
            {"id": "L2A", "duration": 3, "dependencies": ["L1"], "allowed_workers": ["W1", "W2"]},
            {"id": "L2B", "duration": 4, "dependencies": ["L1"], "allowed_workers": ["W2"]},
            {"id": "L3", "duration": 2, "dependencies": ["L2A", "L2B"], "allowed_workers": ["W1", "W2"]},
            {"id": "L4", "duration": 3, "dependencies": ["L3"], "allowed_workers": ["W1"]},
            {"id": "L5", "duration": 1, "dependencies": ["L4"], "allowed_workers": ["W1", "W2"]},
        ]
        workers = {"W1": 0, "W2": 0}
        # L1: W1 [0,2]
        # L2A: W1 [2,5], L2B: W2 [2,6]
        # L3: W1 or W2 [6,8]
        # L4: W1 [8,11]
        # L5: [11,12]
        result = solve(tasks, workers)
        assert_valid_schedule(self, tasks, workers, result)
        self.assertEqual(result["makespan"], 12)

    def test_06_workers_different_start_times(self) -> None:
        """Workers with staggered start times should be respected and utilized optimally."""
        tasks = [
            {"id": "A", "duration": 4, "dependencies": [], "allowed_workers": ["W1", "W2", "W3"]},
            {"id": "B", "duration": 3, "dependencies": [], "allowed_workers": ["W2", "W3"]},
            {"id": "C", "duration": 2, "dependencies": [], "allowed_workers": ["W3"]},
        ]
        workers = {"W1": 5, "W2": 2, "W3": 0}
        # C on W3 [0,2], B on W2 [2,5], A on W3 [2,6] -> makespan 6
        result = solve(tasks, workers)
        assert_valid_schedule(self, tasks, workers, result)
        self.assertEqual(result["makespan"], 6)

    def test_07_ten_tasks_three_workers_scale_and_optimality(self) -> None:
        """10 tasks and 3 workers should solve to exact optimum quickly."""
        tasks = [
            {"id": "T1", "duration": 3, "dependencies": [], "allowed_workers": ["W1", "W2"]},
            {"id": "T2", "duration": 4, "dependencies": [], "allowed_workers": ["W2", "W3"]},
            {"id": "T3", "duration": 2, "dependencies": [], "allowed_workers": ["W1", "W3"]},
            {"id": "T4", "duration": 5, "dependencies": ["T1"], "allowed_workers": ["W1", "W2", "W3"]},
            {"id": "T5", "duration": 3, "dependencies": ["T1", "T2"], "allowed_workers": ["W2"]},
            {"id": "T6", "duration": 2, "dependencies": ["T3"], "allowed_workers": ["W1", "W3"]},
            {"id": "T7", "duration": 4, "dependencies": ["T4", "T6"], "allowed_workers": ["W1", "W2"]},
            {"id": "T8", "duration": 2, "dependencies": ["T5"], "allowed_workers": ["W2", "W3"]},
            {"id": "T9", "duration": 3, "dependencies": ["T7", "T8"], "allowed_workers": ["W1", "W3"]},
            {"id": "T10", "duration": 1, "dependencies": ["T9"], "allowed_workers": ["W1", "W2", "W3"]},
        ]
        workers = {"W1": 0, "W2": 1, "W3": 2}

        t0 = time.perf_counter()
        result = solve(tasks, workers)
        elapsed = time.perf_counter() - t0

        assert_valid_schedule(self, tasks, workers, result)
        self.assertLess(elapsed, 2.0)
        # Critical path T1(3)->T4(5)->T7(4)->T9(3)->T10(1) = 16
        self.assertGreaterEqual(result["makespan"], 16)

    def test_08_duplicate_task_id_raises(self) -> None:
        """Duplicate task IDs must raise ValueError."""
        tasks = [
            {"id": "A", "duration": 2, "dependencies": [], "allowed_workers": ["W1"]},
            {"id": "A", "duration": 3, "dependencies": [], "allowed_workers": ["W1"]},
        ]
        with self.assertRaises(ValueError):
            solve(tasks, {"W1": 0})

    def test_09_invalid_duration_raises(self) -> None:
        """Non-positive, non-int, or boolean duration must raise ValueError."""
        for bad_dur in [0, -1, 2.5, "3", True, False, None]:
            tasks = [
                {"id": "A", "duration": bad_dur, "dependencies": [], "allowed_workers": ["W1"]}
            ]
            with self.subTest(duration=bad_dur):
                with self.assertRaises(ValueError):
                    solve(tasks, {"W1": 0})

    def test_10_nonexistent_dependency_raises(self) -> None:
        """Dependency referencing unknown task ID must raise ValueError."""
        tasks = [
            {"id": "A", "duration": 2, "dependencies": ["MISSING"], "allowed_workers": ["W1"]}
        ]
        with self.assertRaises(ValueError):
            solve(tasks, {"W1": 0})

    def test_11_circular_dependency_raises(self) -> None:
        """Self-loop and multi-node cycles must raise ValueError."""
        self_loop = [
            {"id": "A", "duration": 2, "dependencies": ["A"], "allowed_workers": ["W1"]}
        ]
        with self.assertRaises(ValueError):
            solve(self_loop, {"W1": 0})

        cycle = [
            {"id": "A", "duration": 2, "dependencies": ["C"], "allowed_workers": ["W1"]},
            {"id": "B", "duration": 2, "dependencies": ["A"], "allowed_workers": ["W1"]},
            {"id": "C", "duration": 2, "dependencies": ["B"], "allowed_workers": ["W1"]},
        ]
        with self.assertRaises(ValueError):
            solve(cycle, {"W1": 0})

    def test_12_no_allowed_workers_raises(self) -> None:
        """Task with empty allowed_workers must raise ValueError."""
        tasks = [
            {"id": "A", "duration": 2, "dependencies": [], "allowed_workers": []}
        ]
        with self.assertRaises(ValueError):
            solve(tasks, {"W1": 0})

    def test_13_nonexistent_allowed_worker_raises(self) -> None:
        """Task referencing unknown worker in allowed_workers must raise ValueError."""
        tasks = [
            {"id": "A", "duration": 2, "dependencies": [], "allowed_workers": ["W1", "W99"]}
        ]
        with self.assertRaises(ValueError):
            solve(tasks, {"W1": 0})

    def test_14_invalid_worker_start_time_raises(self) -> None:
        """Worker with negative, non-int, or boolean start time must raise ValueError."""
        tasks = [
            {"id": "A", "duration": 2, "dependencies": [], "allowed_workers": ["W1"]}
        ]
        for bad_start in [-1, -10, 1.5, "0", True, False, None]:
            with self.subTest(start=bad_start):
                with self.assertRaises(ValueError):
                    solve(tasks, {"W1": bad_start})


if __name__ == "__main__":
    unittest.main()
