// Just enough of Compose for the tests to run on a computer: a value that can be changed, and nothing on screen.
package androidx.compose.runtime
import kotlin.reflect.KProperty
class MutableState<T>(var value: T)
fun <T> mutableStateOf(v: T) = MutableState(v)
fun mutableIntStateOf(v: Int) = MutableState(v)
operator fun <T> MutableState<T>.getValue(o: Any?, p: KProperty<*>) = value
operator fun <T> MutableState<T>.setValue(o: Any?, p: KProperty<*>, v: T) { value = v }
