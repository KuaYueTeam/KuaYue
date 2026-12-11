# **KuayueFix**      

#### **注意：含AI生成内容，启动前建议备份存档。**



修复跨越可能导致的存档崩溃：

原因：存档 data/train\_extension\_store.dat 里残留了已不存在的列车的连挂记录，

或记录里的车厢序号超出实际车厢数。模组每 40 tick 取一次列车表

且未判空，于是空指针导致存档崩溃。



###### 使用方法

1\. 解压到任意目录**（不要放进 mods文件夹中）；**

2\. 完全退出游戏；

3\. 双击 KuayueFix.bat或.exe

4\. 按提示操作



###### 命令行

|KuayueFix --scan |只作检查|
|-|-|
|KuayueFix --fix   |检查并修复|
|KuayueFix --minecraft "...(example:D:\\.minecraft" --scan|指定游戏目录|
|KuayueFix --version|滚木|



###### 输出

|√ 正常|未发现异常记录|
|-|-|
|× 发现 N 条问题记录|有异常数据，可能导致存档崩溃，建议修复|
|- 无跨越连挂数据|数据为滚木|
|? 无法判断|create\_tracks.dat变成滚木了|





