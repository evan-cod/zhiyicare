"""问答图：LangGraph 负责分支与状态流转。

流程：
  validate_context → route_intent ─┬─ knowledge → retrieve → compose → cite
                                  ├─ business  → tools    → compose → cite
                                  ├─ mixed     → retrieve → tools → compose → cite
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


def _after_route(state: ChatState) -> str:
    if state.refused or state.steps >= MAX_STEPS:
        return "finalize"
    if state.intent == "knowledge":
        return "retrieve"
    if state.intent == "business":
        return "business"
    if state.intent == "mixed":
        return "retrieve"
    return "finalize"


def _after_retrieve(state: ChatState) -> str:
    if state.intent == "mixed" and not state.refused:
        return "business"
    return "compose"


def _after_business(state: ChatState) -> str:
    return "compose"


def build_graph(container: Container):
    graph = StateGraph(ChatState)

    graph.add_node("validate", partial(nodes.validate_context, container=container))
    graph.add_node("route", partial(nodes.route_intent, container=container))
    graph.add_node("retrieve", partial(nodes.retrieve_knowledge, container=container))
    graph.add_node("business", partial(nodes.query_business, container=container))
    graph.add_node("compose", partial(nodes.compose_answer, container=container))
    graph.add_node("cite", partial(nodes.validate_citations, container=container))
    graph.add_node("finalize", partial(nodes.finalize, container=container))

    graph.add_edge(START, "validate")
    graph.add_edge("validate", "route")
    graph.add_conditional_edges("route", _after_route,
                                {"retrieve": "retrieve", "business": "business", "finalize": "finalize"})
    graph.add_conditional_edges("retrieve", _after_retrieve,
                                {"business": "business", "compose": "compose"})
    graph.add_conditional_edges("business", _after_business, {"compose": "compose"})
    graph.add_edge("compose", "cite")
    graph.add_edge("cite", "finalize")
    graph.add_edge("finalize", END)
    return graph.compile()
