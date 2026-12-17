package com.yunlu.kongjian.core.rules

/**
 * 操作结果统一语义：成功携带数据，失败带可展示文案与原因类别。
 * Repository / ViewModel 用它把“通道不可用、缺权限、被 ROM 拒绝、读写失败”
 * 等失败变成 UI 可展示的状态，而不是崩溃或静默跳过。纯规则，可脱离设备测。
 */
sealed interface OperationResult<out T> {

    /** 操作成功，[data] 为结果数据。 */
    data class Success<out T>(val data: T) : OperationResult<T>

    /** 操作失败，[reason] 为归类，[message] 为可在界面展示的说明。 */
    data class Failed(
        val reason: FailureReason,
        val message: String,
    ) : OperationResult<Nothing>
}

/** 失败原因类别，便于 UI 区分提示与后续重试。 */
enum class FailureReason {
    /** 能力 / 提权通道不可用（如 Shizuku 未运行）。 */
    UNAVAILABLE,

    /** 缺少所需权限（如使用记录权限未授予）。 */
    NO_PERMISSION,

    /** 被系统 / ROM 拦截拒绝（如部分系统应用停用被拒）。 */
    REJECTED,

    /** 文件读写 / 存储访问失败。 */
    IO_ERROR,

    /** 目标应用 / 条目不存在。 */
    NOT_FOUND,

    /** 未归类的未知错误。 */
    UNKNOWN,
}

object OperationResults {

    fun <T> success(data: T): OperationResult.Success<T> = OperationResult.Success(data)

    fun failed(reason: FailureReason, message: String): OperationResult.Failed =
        OperationResult.Failed(reason, message)

    /** 把一段可能抛异常的执行包成 [OperationResult]；异常归为 [FailureReason.UNKNOWN]。 */
    fun <T> fromRunCatching(block: () -> T): OperationResult<T> = runCatching(block)
        .fold(
            onSuccess = { OperationResult.Success(it) },
            onFailure = {
                OperationResult.Failed(
                    FailureReason.UNKNOWN,
                    it.message ?: it.javaClass.simpleName,
                )
            },
        )

}

/** 是否为成功。 */
fun <T> OperationResult<T>.isSuccess(): Boolean = this is OperationResult.Success

/** 取成功数据；失败返回 [fallback]。 */
fun <T> OperationResult<T>.orElse(fallback: T): T = when (this) {
    is OperationResult.Success -> data
    is OperationResult.Failed -> fallback
}
