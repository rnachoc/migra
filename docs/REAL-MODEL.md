# A run with a real model

Migra works without a key, with a small list of rules in the place of a model. This page says how to measure it with a real Claude model. **Nobody has done this run yet**, so this repository has no numbers of a model.

The person who pays does it, because it needs a key and a decision about money. Migra never asks for a key, stores it or prints it.

## Before the run

1. Create an API key for this and nothing else in the [Claude Console](https://platform.claude.com/), and set a spend limit there. That limit is the one that holds if something here is wrong.
2. Choose the model. Prices per million tokens, read on 2026-12-26 on the [pricing page](https://platform.claude.com/docs/en/about-claude/pricing):

| Model | `MIGRA_MODEL` | Input | Cache read | Output |
|---|---|---|---|---|
| Claude Opus 5.6 | `claude-opus-5-6` | $4 | $0.20 | $20 |
| Claude Sonnet 5.6 | `claude-sonnet-5-6` | $2 | $0.10 | $10 |

3. Know the limits of one attempt. The agent stops at the first one that it reaches, and the gate decides about what there is.

| Variable | What it limits | If it is not set |
|---|---|---|
| `MIGRA_AGENT_USD` | dollars | 2 |
| `MIGRA_AGENT_TOKENS` | tokens, those from the cache too | 400000 |
| `MIGRA_AGENT_TOOL_CALLS` | calls to the seven tools | 60 |
| `MIGRA_AGENT_TURNS` | turns of the conversation | 60 |
| `MIGRA_AGENT_SECONDS` | time | 1800 |

A step has at most two attempts of the agent. So one application costs at most its number of steps, times two, times `MIGRA_AGENT_USD`. The plan of the generated applications has 12 steps, which makes 48 dollars with the default. This is a ceiling that comes from the limits and not a forecast. `make eval` works on each eval variant twice, once for each ablation with an agent.

## The run

Enter the key in your own terminal, in bash. `read -s` keeps it out of the history.

```sh
make test-core                    # builds core, needs no model
read -rs ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY
export MIGRA_MODEL=claude-opus-5-6
EVAL_VARIANTS=eval-0 EVAL_OPEN_SOURCE= MIGRA_AGENT_USD=0.50 make eval   # one variant first
make eval                         # all of them, on a clean working copy
```

The reports are in `evals/reports/<model>/`. Each one says "measured with <model> on <date>", and has the tokens, the attempts and the cost for each thousand lines of Java. Read them, commit them, and only then put a number in the README.

After the run, delete the key in the console.

## With a subscription

`claude -p` also works with the subscription of a person, for that person on their own machine. The agent of Migra does not use it: it asks for an API key, because the terms of the subscription are for ordinary use by one person (ADR 0001, section 3). A benchmark of some hours with limits that change during the day would also be hard to repeat.

## Limitations

- A model does not answer twice in the same way. One run is one sample, and `make eval` does not compare the reports of a model with older ones.
- With a model, the agent container has a network, and this network is not restricted to the API (ADR 0016).
- The code of the application goes to the API. The applications of this benchmark are generated or open source. For code of a company, ask its owner first.
- The limit in dollars is checked by the Claude Agent SDK between answers, so an attempt can end slightly above it.
