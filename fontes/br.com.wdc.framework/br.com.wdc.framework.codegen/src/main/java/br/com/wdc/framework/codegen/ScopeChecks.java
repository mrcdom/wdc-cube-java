package br.com.wdc.framework.codegen;

import java.util.ArrayList;
import java.util.List;

import br.com.wdc.framework.cube.Download;

/**
 * What a test checks of the presentation's scopes, beyond the freshness of their contract: that each structure a scope
 * carries is equal by value, so a prop that compares a new value with the one it holds finds a list of equal items
 * loaded again no change, and a remote client does not get it again. A {@link Download} is the exception: each is one
 * offer of a file, equal only to itself.
 *
 * <pre>
 * ScopeChecks.assertStructsEqualByValue(GenerateViewContract.contract(config));
 * </pre>
 */
public final class ScopeChecks {

    private ScopeChecks() {
    }

    /** The structures the scopes carry that are no record and do not declare {@code equals} and {@code hashCode}. */
    public static List<String> structsWithoutValueEquality(GenerateViewContract.Contract contract) {
        var out = new ArrayList<String>();
        for (var struct : contract.structs()) {
            var type = struct.type();
            if (type.isRecord() || type == Download.class) {
                // a download is one offer of a file: offered again, even with the same bytes, it is saved again
                continue;
            }
            try {
                if (type.getMethod("equals", Object.class)
                        .getDeclaringClass() == Object.class) {
                    out.add(type.getName() + " needs equals: an equal value set again would go to the client again");
                }
                if (type.getMethod("hashCode")
                        .getDeclaringClass() == Object.class) {
                    out.add(type.getName() + " needs hashCode, with its equals");
                }
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    /** Fails, naming each, unless every structure the scopes carry is equal by value. */
    public static void assertStructsEqualByValue(GenerateViewContract.Contract contract) {
        if (contract.structs()
                .isEmpty()) {
            throw new AssertionError("The scopes carry no structure: is the presentation's package right?");
        }
        var problems = structsWithoutValueEquality(contract);
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("\n", problems));
        }
    }
}
