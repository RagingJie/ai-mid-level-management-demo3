package com.example.aimiddle.gateway;

/**
 * 统一 Agent 调用接口。上层业务只依赖本接口，不感知具体底座协议。
 */
public interface AgentGateway {

    AgentReply chat(AgentRequest request);

    String provider();

    String model();
}
