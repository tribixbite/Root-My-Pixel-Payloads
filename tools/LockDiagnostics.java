import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Comparator;

/** Read-only Android shell entry point; uses the installed framework's Binder proxies. */
public final class LockDiagnostics {
    private LockDiagnostics() {}

    private static Throwable cause(Throwable error) {
        return error instanceof InvocationTargetException
                ? ((InvocationTargetException) error).getTargetException() : error;
    }

    private static Object service(String name, Class<?> stub) throws ReflectiveOperationException {
        Class<?> binder = Class.forName("android.os.IBinder");
        Object handle = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, name);
        if (handle == null) throw new IllegalStateException("Service unavailable: " + name);
        return stub.getMethod("asInterface", binder).invoke(null, handle);
    }

    private static void mapping(Class<?> api, Class<?> stub, String name) {
        for (Method method : api.getMethods()) {
            if (method.getName().equals(name)) System.out.println("signature: " + method);
        }
        try {
            Field transaction = stub.getDeclaredField("TRANSACTION_" + name);
            transaction.setAccessible(true);
            System.out.println("transaction " + name + "=" + transaction.getInt(null));
        } catch (ReflectiveOperationException | SecurityException error) {
            System.out.println("transaction " + name + "=UNKNOWN: " + cause(error));
        }
    }

    private static boolean query(Object proxy, Method method, Object... args) {
        try {
            Object value = method.invoke(proxy, args);
            System.out.println(method.getName() + "=" + String.valueOf(value));
            return value != null;
        } catch (ReflectiveOperationException | SecurityException error) {
            System.out.println(method.getName() + "=UNKNOWN: " + cause(error));
            return false;
        }
    }

    private static boolean carriers() {
        try {
            Class<?> api = Class.forName("com.android.internal.telephony.ITelephony");
            Class<?> stub = Class.forName("com.android.internal.telephony.ITelephony$Stub");
            // Print setter metadata only. This helper never invokes any setter.
            mapping(api, stub, "setAllowedCarriers");
            mapping(api, stub, "getAllowedCarriers");
            Object phone = service("phone", stub);
            Method[] methods = api.getMethods();
            Arrays.sort(methods, Comparator.comparing(Method::toString));
            for (Method method : methods) {
                if (!method.getName().equals("getAllowedCarriers")) continue;
                Class<?>[] parameters = method.getParameterTypes();
                if (parameters.length == 0) return query(phone, method);
                if (parameters.length == 1 && parameters[0] == String.class) {
                    return query(phone, method, "com.android.shell");
                }
            }
            System.out.println("getAllowedCarriers=UNKNOWN: unsupported installed signature");
        } catch (ReflectiveOperationException | SecurityException | IllegalStateException error) {
            System.out.println("carrierRestrictions=UNKNOWN: " + cause(error));
        }
        return false;
    }

    private static boolean oem() {
        try {
            Class<?> api = Class.forName("android.service.oemlock.IOemLockService");
            Class<?> stub = Class.forName("android.service.oemlock.IOemLockService$Stub");
            Object lock = service("oem_lock", stub);
            try {
                query(lock, api.getMethod("getLockName"));
            } catch (NoSuchMethodException error) {
                System.out.println("getLockName=UNKNOWN: " + error);
            }
            // Avoid isOemUnlockAllowed(): AOSP's combined getter also writes the
            // persistent-data-block bit. The two individual getters only read.
            boolean success = true;
            for (String name : new String[] {
                    "isOemUnlockAllowedByCarrier", "isOemUnlockAllowedByUser"}) {
                mapping(api, stub, name);
                try {
                    success &= query(lock, api.getMethod(name));
                } catch (NoSuchMethodException error) {
                    System.out.println(name + "=UNKNOWN: " + error);
                    success = false;
                }
            }
            return success;
        } catch (ReflectiveOperationException | SecurityException | IllegalStateException error) {
            System.out.println("oemLock=UNKNOWN: " + cause(error));
            return false;
        }
    }

    public static void main(String[] args) {
        if (args.length != 0) {
            System.err.println("Usage: LockDiagnostics (no arguments; read-only)");
            System.exit(2);
        }
        boolean carrierResult = carriers();
        boolean oemResult = oem();
        System.out.println("diagnosticsComplete=" + (carrierResult && oemResult));
        if (!carrierResult || !oemResult) System.exit(1);
    }
}
