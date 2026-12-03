package frc.robot;

import edu.wpi.first.wpilibj.TimedRobot;
import edu.wpi.first.wpilibj.Timer;
import edu.wpi.first.wpilibj2.command.CommandScheduler;
import java.util.Iterator;
import java.util.List;

public class Robot extends TimedRobot {
  private final RobotContainer container = new RobotContainer();
  private final frc.robot.subsystems.Vision vision = new frc.robot.subsystems.Vision(); // fine
  private final List<String> messages = List.of("a", "b");

  @Override
  public void robotInit() {
    System.out.println("Robot starting"); // fine: runs once
  }

  @Override
  public void robotPeriodic() {
    CommandScheduler.getInstance().run();
    // fine: runs on its own thread, not the robot loop
    new Thread(() -> Timer.delay(1.0)).start();
    // fine: an ordinary loop over a list, not a wait
    Iterator<String> it = messages.iterator();
    while (it.hasNext()) {
      it.next();
    }
  }

  @Override
  public void autonomousInit() {
    Timer.delay(0.25); // planted: LOOP-BLOCK on the main thread
  }
}
