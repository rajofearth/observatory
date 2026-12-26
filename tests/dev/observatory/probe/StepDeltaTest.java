package dev.observatory.probe;
final class StepDeltaTest {
    public static void main(String[] args){
        assert StepDelta.delta(-1,0,10000,1000)==0;
        assert StepDelta.delta(100,1000,105,2000)==5;
        assert StepDelta.delta(100,1000,100,2000)==0;
        assert StepDelta.delta(100,1000,2,2000)==0;
        assert StepDelta.delta(100,2000,105,1000)==0;
        assert StepDelta.delta(100,2000,105,2000)==0;
        assert StepDelta.delta(100,1000,1000,2000)==0;
        assert StepDelta.delta(100,1000,500,61000)==400;
        assert StepDelta.delta(100,1000,200000,36000000)==0;
        System.out.println("9 conservative step counter baseline/rate checks passed");
    }
}
