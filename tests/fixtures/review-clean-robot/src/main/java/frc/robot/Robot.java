package frc.robot;

import edu.wpi.first.wpilibj.TimedRobot;
import edu.wpi.first.wpilibj.Timer;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.CommandScheduler;
import java.util.Iterator;
import java.util.List;

public class Robot extends TimedRobot {
  private final RobotContainer container = new RobotContainer();
  private final frc.robot.subsystems.Vision vision = new frc.robot.subsystems.Vision();
  private final List<String> messages = List.of("a", "b");
  private Command auto;

  @Override
  public void robotInit() {
    System.out.println("Robot starting"); // clean: LOOP-PRINT (runs once)
  }

  @Override
  public void robotPeriodic() {
    CommandScheduler.getInstance().run();
    // clean: LOOP-BLOCK (runs on its own thread, not the robot loop)
    new Thread(() -> Timer.delay(1.0)).start();
    // clean: LOOP-BLOCK (an ordinary loop over a list, not a wait)
    Iterator<String> it = messages.iterator();
    while (it.hasNext()) {
      it.next();
    }
  }

  @Override
  public void autonomousInit() {
    auto = container.autoCommand(); // clean: LOOP-BLOCK (the wait is a command inside the auto)
    CommandScheduler.getInstance().schedule(auto);
  }

  @Override
  public void teleopInit() {
    if (auto != null) {
      auto.cancel();
    }
  }
}
