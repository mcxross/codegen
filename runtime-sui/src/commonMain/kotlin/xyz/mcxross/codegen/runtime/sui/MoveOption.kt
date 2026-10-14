package xyz.mcxross.codegen.runtime.sui

/** Explicitly preserves every option layer, including Some(None). */
public sealed interface MoveOption<out T> {
  public data object None : MoveOption<Nothing>

  public data class Some<T : Any>(public val value: T) : MoveOption<T>

  public companion object {
    public fun <T : Any> fromNullable(value: T?): MoveOption<T> =
      if (value == null) None else Some(value)
  }
}
