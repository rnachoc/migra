"""Tests of the fake model and of the trajectories it reads.

Author: Ignacio Rodriguez Caro
"""

import json
from pathlib import Path

import pytest

from migra_agent.fake_model import FakeModel, Proposal, load_trajectories


def _proposal(step_id: str, attempt: int) -> Proposal:
    """Build a proposal whose diff names its attempt."""
    return Proposal(step_id=step_id, attempt=attempt, unified_diff=f"diff {attempt}", rationale="r")


def test_returns_recorded_proposal_for_each_attempt() -> None:
    """The attempt number selects the proposal."""
    model = FakeModel({"java-8-to-11": [_proposal("java-8-to-11", 1), _proposal("java-8-to-11", 2)]})

    assert model.propose("java-8-to-11", 1).unified_diff == "diff 1"
    assert model.propose("java-8-to-11", 2).unified_diff == "diff 2"


def test_is_deterministic() -> None:
    """The same question gets the same answer."""
    model = FakeModel({"step": [_proposal("step", 1)]})

    assert model.propose("step", 1) == model.propose("step", 1)


def test_returns_none_when_nothing_was_recorded() -> None:
    """No proposal for an attempt or a step that is not in the recording."""
    model = FakeModel({"step": [_proposal("step", 1)]})

    assert model.propose("step", 2) is None
    assert model.propose("unknown-step", 1) is None


def test_rejects_attempt_below_one() -> None:
    """Attempts start at 1."""
    with pytest.raises(ValueError, match="attempt must be >= 1"):
        FakeModel({}).propose("step", 0)


def test_later_changes_to_the_input_do_not_change_the_model() -> None:
    """The model keeps its own copy of the recording."""
    recorded = [_proposal("step", 1)]
    model = FakeModel({"step": recorded})

    recorded.append(_proposal("step", 2))

    assert model.propose("step", 2) is None


def test_loads_trajectories_from_json(tmp_path: Path) -> None:
    """The position in the list becomes the attempt number."""
    path = tmp_path / "trajectory.json"
    recorded = {"steps": {"junit-4-to-5": [{"unified_diff": "--- a\n+++ b\n", "rationale": "fix import"}]}}
    path.write_text(json.dumps(recorded), encoding="utf-8")

    trajectories = load_trajectories(path)

    assert trajectories["junit-4-to-5"][0] == Proposal(
        step_id="junit-4-to-5", attempt=1, unified_diff="--- a\n+++ b\n", rationale="fix import"
    )


def test_rejects_entry_without_diff(tmp_path: Path) -> None:
    """An incomplete recording fails when it is loaded, not in the middle of a run."""
    path = tmp_path / "trajectory.json"
    path.write_text(json.dumps({"steps": {"step": [{"rationale": "no diff"}]}}), encoding="utf-8")

    with pytest.raises(ValueError, match="unified_diff"):
        load_trajectories(path)
