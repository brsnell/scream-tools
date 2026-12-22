package first.robot.opmodes;

import org.wpilib.opmode.PeriodicOpMode;

public class Drive extends PeriodicOpMode {
  @Override
  public void start() {
    try {
      Thread.sleep(100); // planted: LOOP-BLOCK in an OpMode
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
