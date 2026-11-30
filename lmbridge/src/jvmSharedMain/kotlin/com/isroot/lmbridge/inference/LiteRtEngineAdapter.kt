package com.isroot.lmbridge.inference

import com.google.ai.edge.litertlm.ActivationDataType
import com.google.ai.edge.litertlm.Backend as LiteRtBackend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import com.isroot.lmbridge.LMBridge
import com.isroot.lmbridge.Logger
import com.isroot.lmbridge.models.ChatConfig
import com.isroot.lmbridge.models.ChatMessage
import com.isroot.lmbridge.models.DocumentReader
import com.isroot.lmbridge.models.GenerationChunk
import com.isroot.lmbridge.models.GenerationStats
import com.isroot.lmbridge.models.LMBridgeError
import com.isroot.lmbridge.models.MultimodalContent
import com.isroot.lmbridge.models.Tool
import com.isroot.lmbridge.models.ToolResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * litertlm(`com.google.ai.edge.litertlm`) 구현 어댑터.
 *
 * **이 파일이 프로젝트에서 litertlm 타입을 import하는 유일한 곳이다**(어댑터 경계).
 * 모든 엔진/세션 호출은 단일 [dispatcher]에서 직렬화되어 스레드 안전을 보장한다.
 */
internal class LiteRtEngineAdapter(
    private val dispatcher: CoroutineDispatcher = defaultEngineDispatcher(),
) : InferenceEngine {

    private companion object {
        const val TAG = "LiteRtEngineAdapter"
    }

    /** 초기화 시 확정한 NPU 라이브러리 경로(백엔드 변환에 사용). */
    @Volatile
    private var nativeLibraryDir: String? = null

    /** 초기화 시 확정한 CPU 스레드 수(null이면 litertlm 기본). */
    @Volatile
    private var cpuThreadCount: Int? = null

    @Volatile
    private var engine: Engine? = null

    /** 인메모리 입력 1건당 최대 바이트(초기화 시 [EngineInit]에서 확정). */
    @Volatile
    private var maxInputBytes: Long = Long.MAX_VALUE

    override val isInitialized: Boolean
        get() = engine?.isInitialized() == true

    override suspend fun initialize(init: EngineInit) = withContext(dispatcher) {
        Logger.d(
            TAG,
            "Initializing engine (backend=${init.backend}, maxTokens=${init.maxTokens}, " +
                "maxNumImages=${init.maxNumImages}, visionBackend=${init.visionBackend}, " +
                "audioBackend=${init.audioBackend}, maxInputBytes=${init.maxInputBytes}, " +
                "activationPrecision=${init.activationPrecision ?: "default"})",
        )
        InitFailures.checkHeader(init.modelPath)?.let { reason ->
            throw LMBridgeError.InvalidModel(init.modelPath, reason = reason)
        }
        maxInputBytes = init.maxInputBytes
        nativeLibraryDir = init.nativeLibraryDir
        cpuThreadCount = init.cpuThreadCount
        applyNativeLogSeverity()

        // MTP(speculative decoding) 및 벤치마크 수집 활성화. 엔진 생성 전에 설정해야 한다.
        @OptIn(ExperimentalApi::class)
        ExperimentalFlags.enableSpeculativeDecoding = init.enableSpeculativeDecoding
        @OptIn(ExperimentalApi::class)
        ExperimentalFlags.enableBenchmark = init.enableBenchmark

        // 비전 활성 시(maxNumImages>0) 비전 백엔드가 지정되지 않았으면 메인 백엔드를 따른다.
        // 지정되지 않고 비전도 비활성이면 null로 두어 native 기본(비전 미할당)을 유지한다.
        val visionEnabled = (init.maxNumImages ?: 0) > 0
        val visionBackend = when {
            init.visionBackend != null -> toLiteRtBackend(init.visionBackend)
            visionEnabled -> toLiteRtBackend(init.backend)
            else -> null
        }

        val config = EngineConfig(
            modelPath = init.modelPath,
            backend = toLiteRtBackend(init.backend),
            visionBackend = visionBackend,
            audioBackend = init.audioBackend?.let { toLiteRtBackend(it) },
            maxNumTokens = init.maxTokens,
            maxNumImages = init.maxNumImages,
            cacheDir = init.cacheDir,
            activationDataType = init.activationPrecision?.let {
                when (it) {
                    LMBridge.ActivationPrecision.FLOAT32 -> ActivationDataType.FLOAT32
                    LMBridge.ActivationPrecision.FLOAT16 -> ActivationDataType.FLOAT16
                    LMBridge.ActivationPrecision.INT16 -> ActivationDataType.INT16
                    LMBridge.ActivationPrecision.INT8 -> ActivationDataType.INT8
                }
            },
        )
        try {
            engine = Engine(config).apply { initialize() }
            Logger.d(TAG, "Engine initialized")
        } catch (e: Throwable) {
            throw InitFailures.classify(e, init.backend, init.modelPath)
        }
    }

    override fun newSession(config: ChatConfig): EngineSession {
        val eng = engine ?: throw LMBridgeError.NotInitialized()
        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(config.systemInstruction),
            initialMessages = config.history.map { it.toLiteRtMessage() },
            tools = config.tools.map { it.toToolProvider() },
            samplerConfig = config.sampler?.let {
                SamplerConfig(topK = it.topK, topP = it.topP, temperature = it.temperature, seed = it.seed)
            },
            automaticToolCalling = config.automaticToolCalling,
            maxOutputToken = config.maxOutputTokens,
            thinkingConfig = config.thinking?.let {
                ThinkingConfig(enableThinking = it.enabled, thinkingTokenBudget = it.tokenBudget)
            },
        )
        val conversation = eng.createConversation(conversationConfig)
        return LiteRtSession(conversation, dispatcher, maxInputBytes)
    }

    override fun close() {
        engine?.close()
        engine = null
    }

    private fun toLiteRtBackend(backend: LMBridge.Backend): LiteRtBackend = when (backend) {
        LMBridge.Backend.CPU -> LiteRtBackend.CPU(threadCount = cpuThreadCount)
        LMBridge.Backend.GPU -> LiteRtBackend.GPU()
        LMBridge.Backend.NPU -> nativeLibraryDir?.let { LiteRtBackend.NPU(nativeLibraryDir = it) }
            ?: LiteRtBackend.NPU()
    }

    /** SDK 로그 레벨을 네이티브(litertlm C++) 로그 하한에 반영한다. */
    private fun applyNativeLogSeverity() {
        val severity = when (LMBridge.logLevel) {
            LMBridge.LogLevel.OFF -> LogSeverity.INFINITY
            LMBridge.LogLevel.ERROR -> LogSeverity.ERROR
            LMBridge.LogLevel.WARN -> LogSeverity.WARNING
            LMBridge.LogLevel.DEBUG -> LogSeverity.INFO
            LMBridge.LogLevel.VERBOSE -> LogSeverity.VERBOSE
        }
        try {
            Engine.setNativeMinLogSeverity(severity)
        } catch (e: Throwable) {
            Logger.w(TAG, "setNativeMinLogSeverity failed: ${e.message}")
        }
    }
}

/**
 * litertlm `Conversation` 래핑 세션.
 * 자신의 [conversation] 참조를 보관하므로 [cancel]이 실제로 동작한다(과거 no-op 버그 해결).
 */
private class LiteRtSession(
    private val conversation: Conversation,
    private val dispatcher: CoroutineDispatcher,
    private val maxInputBytes: Long,
) : EngineSession {

    private companion object {
        const val TAG = "LiteRtSession"
        const val THOUGHT_CHANNEL = "thought"
    }

    /**
     * 직전 응답의 첫 토큰 지연(초). 전송 직전부터 첫 출력(답변·추론·도구 호출)까지 직접 잰다.
     * litertlm BenchmarkInfo의 TTFT는 대화의 첫 턴 값에 고정되어 턴별 값으로 쓸 수 없다.
     */
    @Volatile
    private var lastTimeToFirstTokenSeconds: Double? = null

    override fun send(parts: List<MultimodalContent>): Flow<GenerationChunk> =
        // 입력 변환(파일 IO/인코딩)은 실패할 수 있다. 조용히 삼키지 않고
        // GenerationChunk.Error로 표면화한 뒤 스트림을 닫는다.
        stream("multimodal input") { callback ->
            conversation.sendMessageAsync(Contents.of(parts.toLiteRtContents(maxInputBytes)), callback)
        }

    override fun sendToolResponses(responses: List<ToolResponse>): Flow<GenerationChunk> =
        stream("tool responses") { callback ->
            val message = Message.tool(
                Contents.of(responses.map { Content.ToolResponse(it.name, it.resultJson) }),
            )
            conversation.sendMessageAsync(message, callback)
        }

    @OptIn(ExperimentalApi::class)
    override suspend fun stats(): GenerationStats = withContext(dispatcher) {
        val tokens = conversation.getTokenCount()
        // 벤치마크 비활성 시 네이티브가 예외를 던질 수 있으므로 토큰 수만 반환한다.
        val bench = try {
            conversation.getBenchmarkInfo()
        } catch (e: Throwable) {
            null
        }
        GenerationStats(
            contextTokens = tokens,
            timeToFirstTokenSeconds = lastTimeToFirstTokenSeconds,
            prefillTokens = bench?.lastPrefillTokenCount,
            decodeTokens = bench?.lastDecodeTokenCount,
            prefillTokensPerSecond = bench?.lastPrefillTokensPerSecond,
            decodeTokensPerSecond = bench?.lastDecodeTokensPerSecond,
        )
    }

    /**
     * [sendWith]가 입력을 변환해 전송하면, 그 응답을 [GenerationChunk]로 스트리밍한다.
     * 변환/전송 실패는 [GenerationChunk.Error]로 표면화한다.
     */
    private fun stream(
        label: String,
        sendWith: (MessageCallback) -> Unit,
    ): Flow<GenerationChunk> = callbackFlow {
        val sentAtNanos = System.nanoTime()
        var firstOutputSeen = false
        lastTimeToFirstTokenSeconds = null
        val callback = object : MessageCallback {
            override fun onMessage(message: Message) {
                val thought = message.channels[THOUGHT_CHANNEL]?.takeIf { it.isNotEmpty() }
                // 정식 텍스트 추출 (message.toString() 사용 금지 — 디버그 문자열 오염 방지)
                val text = message.extractText()
                if (!firstOutputSeen && (thought != null || text.isNotEmpty() || message.toolCalls.isNotEmpty())) {
                    firstOutputSeen = true
                    lastTimeToFirstTokenSeconds = (System.nanoTime() - sentAtNanos) / 1e9
                }
                // 추론(thinking)은 답변과 분리된 thought 채널로 온다.
                thought?.let { trySend(GenerationChunk.Thought(it)) }
                if (text.isNotEmpty()) trySend(GenerationChunk.Token(text))
                // 도구 호출을 구조화하여 노출
                message.toolCalls.forEach { call ->
                    trySend(GenerationChunk.ToolCall(call.name, call.arguments.toJsonString()))
                }
            }

            override fun onDone() {
                trySend(GenerationChunk.Done)
                close()
            }

            override fun onError(throwable: Throwable) {
                Logger.e(TAG, "Generation error", throwable)
                trySend(GenerationChunk.Error(LMBridgeError.from(throwable)))
                close()
            }
        }

        try {
            sendWith(callback)
        } catch (e: Throwable) {
            Logger.e(TAG, "Failed to send $label", e)
            trySend(GenerationChunk.Error(LMBridgeError.from(e)))
            close()
        }
        awaitClose { runCatchingCancel() }
    }.flowOn(dispatcher)

    override fun cancel() = runCatchingCancel()

    override fun close() {
        runCatchingCancel()
        try {
            conversation.close()
        } catch (e: Throwable) {
            Logger.w(TAG, "Failed to close conversation: ${e.message}")
        }
    }

    private fun runCatchingCancel() {
        try {
            conversation.cancelProcess()
        } catch (e: Throwable) {
            Logger.w(TAG, "cancelProcess failed: ${e.message}")
        }
    }
}

// ---- litertlm 변환 헬퍼 (어댑터 경계 내부) ----

private fun ChatMessage.toLiteRtMessage(): Message = when (role) {
    ChatMessage.Role.USER -> Message.user(text)
    ChatMessage.Role.MODEL -> Message.model(text)
}

private fun Message.extractText(): String =
    contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }

private fun List<MultimodalContent>.toLiteRtContents(maxInputBytes: Long): List<Content> = map { part ->
    when (part) {
        is MultimodalContent.Text -> Content.Text(part.text)
        is MultimodalContent.ImageBytes -> {
            requireWithinBudget(part.bytes.size.toLong(), maxInputBytes, "Image")
            Content.ImageBytes(part.bytes)
        }
        is MultimodalContent.ImageFile -> Content.ImageFile(requireReadableFile(part.path, "Image"))
        is MultimodalContent.AudioBytes -> {
            requireWithinBudget(part.bytes.size.toLong(), maxInputBytes, "Audio")
            Content.AudioBytes(part.bytes)
        }
        is MultimodalContent.AudioFile -> Content.AudioFile(requireReadableFile(part.path, "Audio"))
        is MultimodalContent.Document ->
            Content.Text(buildDocumentPrompt(DocumentReader.read(part.path, part.charset, maxInputBytes)))
    }
}

/**
 * 인메모리 입력(오디오/이미지 바이트) 1건의 크기가 기기-적응형 예산을 넘으면
 * [LMBridgeError.InvalidInput]으로 표면화한다. 파일 경로 소스는 힙에 적재되지 않으므로
 * 이 검사를 거치지 않는다.
 */
private fun requireWithinBudget(size: Long, maxBytes: Long, label: String) {
    if (size > maxBytes) {
        throw LMBridgeError.InvalidInput(
            "$label too large: $size bytes (max $maxBytes). " +
                "Use a file source (imageFile/audioFile) or raise the limit via " +
                "LMBridgeClient.Builder.setMaxInputBytes().",
        )
    }
}

private fun buildDocumentPrompt(body: String): String =
    "Based on the following document, answer the user's request.\n\nDocument content:\n$body"

/** 파일 소스(이미지/오디오)의 존재·가독성을 검증하고 절대경로를 돌려준다. */
private fun requireReadableFile(path: String, label: String): String {
    val file = File(path)
    if (!file.exists() || !file.isFile || !file.canRead()) {
        throw LMBridgeError.InvalidInput("$label file not found or unreadable: $path")
    }
    return file.absolutePath
}

private fun Map<String, Any?>.toJsonString(): String = toJsonElement().toString()

/** litertlm이 넘기는 도구 인자(문자열·숫자·불리언·목록·맵)를 JSON으로 바꾼다. */
private fun Any?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Map<*, *> -> JsonObject(entries.associate { (k, v) -> k.toString() to v.toJsonElement() })
    is Iterable<*> -> JsonArray(map { it.toJsonElement() })
    is Array<*> -> JsonArray(map { it.toJsonElement() })
    else -> JsonPrimitive(toString())
}

/**
 * LMBridge [Tool] → litertlm [ToolProvider] 변환.
 *
 * OpenAI 함수-호출 스키마 형식의 JSON을 생성하여 [OpenApiTool]로 감싼다.
 * [Tool.executor]가 없으면 실행은 no-op("{}")이며, 모델의 호출은
 * [GenerationChunk.ToolCall]로 소비 앱에 전달된다.
 */
private fun Tool.toToolProvider(): ToolProvider {
    val declaration = this
    val schema = buildJsonObject {
        put("name", declaration.name)
        put("description", declaration.description)
        putJsonObject("parameters") {
            put("type", "object")
            putJsonObject("properties") {
                declaration.params.forEach { p ->
                    putJsonObject(p.name) {
                        put("type", p.type)
                        if (p.description.isNotEmpty()) put("description", p.description)
                    }
                }
            }
            put("required", buildJsonArray { declaration.params.filter { it.required }.forEach { add(JsonPrimitive(it.name)) } })
        }
    }.toString()

    val openApiTool = object : OpenApiTool {
        override fun getToolDescriptionJsonString(): String = schema

        override fun execute(paramsJsonString: String): String {
            val handler = declaration.executor ?: return "{}"
            return try {
                handler(parseArgs(paramsJsonString))
            } catch (e: Exception) {
                buildJsonObject { put("error", e.message ?: "tool execution failed") }.toString()
            }
        }
    }
    return tool(openApiTool)
}

/** 엔진 호출을 직렬화하는 단일 스레드 디스패처. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun defaultEngineDispatcher(): CoroutineDispatcher =
    Dispatchers.Default.limitedParallelism(1)

private fun parseArgs(json: String): Map<String, Any?> = try {
    (Json.parseToJsonElement(json) as? JsonObject)?.mapValues { (_, v) -> v.toKotlinValue() } ?: emptyMap()
} catch (e: Exception) {
    emptyMap()
}

/** 도구 인자 JSON을 Kotlin 값(String·Int/Long/Double·Boolean·List·Map)으로 바꾼다. */
private fun JsonElement.toKotlinValue(): Any? = when (this) {
    JsonNull -> null
    is JsonPrimitive -> if (isString) content else booleanOrNull ?: intOrNull ?: longOrNull ?: doubleOrNull ?: content
    is JsonArray -> map { it.toKotlinValue() }
    is JsonObject -> mapValues { (_, v) -> v.toKotlinValue() }
}
