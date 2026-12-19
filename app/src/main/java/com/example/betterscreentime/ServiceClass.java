package com.example.betterscreentime;

public class ServiceClass {
    public static boolean CheckIfXNotBefore(String task)
    {
        if (!task.isEmpty())
            return task.charAt(task.length() - 1) != 'x';
        else
            return false;
    }
    public static boolean CheckIfXandYNotBefore(String task)
    {
        if (!task.isEmpty())
            return task.charAt(task.length() - 1) != 'x' && task.charAt(task.length() - 1) != 'y';
        else
            return false;
    }
    private static final int COEFFICIENT_MIN=-5;
    private static final int COEFFICIENT_MAX=5-COEFFICIENT_MIN;
    public static final int VARIABLE_MIN=-5;
    public static final int VARIABLE_MAX=5-VARIABLE_MIN;
    public static String GenerateSystem(int x,int y,int z)
    {
        String task="";
        int x1,x2,x3;
        int y1,y2,y3;
        int z1,z2,z3;
        x1=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (x1==1) task+="x";
        else if (x1==-1) task+="-x";
        else if (x1!=0) task+=x1+"x";
        y1=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (y1==1) {
            if (ServiceClass.CheckIfXNotBefore(task)) task += "y";
            else task += "+y";
        }
        else if (y1==-1) task+="-y";
        else if (y1>0) {
            if (ServiceClass.CheckIfXNotBefore(task)) task += y1 + "y";
            else task += "+" + y1 + "y";
        }
        else if (y1<0) task+=y1+"y";
        z1=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (z1==1) {
            if (ServiceClass.CheckIfXandYNotBefore(task)) task += "z";
            else task += "+z";
        }
        else if (z1==-1) task+="-z";
        else if (z1>0) {
            if (ServiceClass.CheckIfXandYNotBefore(task)) task += z1 + "z";
            else task += "+" + z1 + "z";
        }
        else if (z1<0) task+=z1+"z";
        int rez1=x1*x+y1*y+z1*z;
        task+="="+rez1+"\n";
        x2=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (x2==1) task+="x";
        else if (x2==-1) task+="-x";
        else if (x2!=0)  task+=x2+"x";
        y2=(int)(Math.random()*10)-5;
        if (y2==1) {
            if (ServiceClass.CheckIfXNotBefore(task)) task += "y";
            else task += "+y";
        }
        else if (y2==-1) task+="-y";
        else if (y2>0) {
            if (ServiceClass.CheckIfXNotBefore(task)) task += y2 + "y";
            else task += "+" + y2 + "y";
        }
        else if (y2<0) task+=y2+"y";
        z2=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (z2==1) {
            if (ServiceClass.CheckIfXandYNotBefore(task)) task += "z";
            else task += "+z";
        }
        else if (z2==-1) task+="-z";
        else if (z2>0) {
            if (ServiceClass.CheckIfXandYNotBefore(task)) task += z2 + "z";
            else task += "+" + z2 + "z";
        }
        else if (z2<0) task+=z2+"z";
        int rez2=x2*x+y2*y+z2*z;
        task+="="+rez2+"\n";
        x3=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (x3==1) task+="x";
        else if (x3==-1) task+="-x";
        else if (x3!=0)task+=x3+"x";
        y3=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (y3==1) {
            if (ServiceClass.CheckIfXNotBefore(task)) task += "y";
            else task += "+y";
        }
        else if (y3==-1) task+="-y";
        else if (y3>0) {
            if (ServiceClass.CheckIfXNotBefore(task)) task += y3 + "y";
            else task += "+" + y3 + "y";
        }
        else if (y3<0) task+=y3+"y";
        z3=(int)(Math.random()*COEFFICIENT_MAX)+COEFFICIENT_MIN;
        if (z3==1) {
            if (ServiceClass.CheckIfXandYNotBefore(task)) task += "z";
            else task += "+z";
        }
        else if (z3==-1) task+="-z";
        else if (z3>0) {
            if (ServiceClass.CheckIfXandYNotBefore(task)) task += z3 + "z";
            else task += "+" + z3 + "z";
        }
        else if (z3<0) task+=z3+"z";
        int rez3=x3*x+y3*y+z3*z;
        task+="="+rez3;
        return task;
    }
}
