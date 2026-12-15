"""问答图：LangGraph 负责分支与状态流转。

流程：
  validate_context → route_intent ─┬─ knowledge → retrieve → compose → cite
                                  ├─ business  → tools    → compose → cite
                                  ├─ mixed     → retrieve → tools → compose → cite
                                  ├─ assistant → finalize
                                  └─ unsupported → finalize

只使用 Node 与条件边，不引入另一套编排框架。
"""

from __future__ import annotations

from functools import partial

from langgraph.graph import END, START, StateGraph

from zhiyi_ai.application.dependencies import Container
from zhiyi_ai.graphs.chat import nodes
from zhiyi_ai.graphs.chat.policies import MAX_STEPS
from zhiyi_ai.graphs.chat.state import ChatState


def _should_finalize(state: ChatState) -> bool:
    return state.refused or state.steps >= MAX_STEPS


def _after_validate(state: ChatState) -> str:
    return "finalize" if state.refused else "route"


def _after_route(state: ChatState) -> str:
    if _should_finalize(state):
        return "finalize"
    if state.intent == "knowledge":
        return "retrieve"
    if state.intent == "business":
        return "business"
    if state.intent == "mixed":
        return "retrieve"
    return "finalize"


def _after_retrieve(state: ChatState) -> str:
    if _should_finalize(state):
        return "finalize"
    if state.intent == "mixed":
        return "business"
    return "compose"


def _after_business(state: ChatState) -> str:
    return "finalize" if _should_finalize(state) else "compose"


def build_graph(container: Container):
    graph = StateGraph(ChatState)

    graph.add_node("validate", nodes.validate_context)
    graph.add_node("route", partial(nodes.route_intent, container=container))
    graph.add_node("retrieve", partial(nodes.retrieve_knowledge, container=container))
    graph.add_node("business", partial(nodes.query_business, container=container))
    graph.add_node("compose", partial(nodes.compose_answer, container=container))
    graph.add_node("cite", nodes.validate_citations)
    graph.add_node("finalize", nodes.finalize)

    graph.add_edge(START, "validate")
    graph.add_conditional_edges("validate", _after_validate,
                                {"route": "route", "finalize": "finalize"})
    graph.add_conditional_edges("route", _after_route,
                                {"retrieve": "retrieve", "business": "business", "finalize": "finalize"})
    graph.add_conditional_edges("retrieve", _after_retrieve,
                                {"business": "business", "compose": "compose", "finalize": "finalize"})
    graph.add_conditional_edges("business", _after_business,
                                {"compose": "compose", "finalize": "finalize"})
    graph.add_edge("compose", "cite")
    graph.add_edge("cite", "finalize")
    graph.add_edge("finalize", END)
    return graph.compile()
