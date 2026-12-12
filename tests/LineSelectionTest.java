package app.publictv.tv;

public final class LineSelectionTest {
    private static void expect(int wanted, int actual) {
        if (wanted != actual) throw new AssertionError(wanted + " != " + actual);
    }
    public static void main(String[] args) {
        String[] urls={"new-ac3","old-aac","backup"};
        boolean[] all={true,true,true};
        boolean[] noAc3={false,true,true};
        // A newly published default must supersede a remembered slow old line.
        expect(0,LineSelection.preferred(urls,all,"old-aac",4,5));
        expect(1,LineSelection.preferred(urls,all,"old-aac",5,5));
        expect(1,LineSelection.preferred(urls,noAc3,"new-ac3",5,5));
        expect(0,LineSelection.preferred(urls,all,"removed",5,5));
        expect(0,LineSelection.preferred(new String[]{"ac3"},new boolean[]{false},"",0,5));
    }
}
